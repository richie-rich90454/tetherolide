package com.tetherolide.agent;

import com.tetherolide.agent.subagent.SubagentListener;
import com.tetherolide.agent.subagent.SubagentManager;
import com.tetherolide.agent.subagent.SubagentRequest;
import com.tetherolide.agent.subagent.SubagentResult;
import com.tetherolide.cache.CacheKeyPlan;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.context.ContextBuilder;
import com.tetherolide.context.ContextRequest;
import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.context.IncrementalSummarizer;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.Ids;
import com.tetherolide.domain.TokenUsage;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.policy.ErrorText;
import com.tetherolide.policy.PermissionDecision;
import com.tetherolide.policy.PermissionEngine;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.policy.ToolOperation;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.provider.ToolSchemaBuilder;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded native agent loop: plan, infer, authorize, execute, checkpoint, repeat. */
public class AgentExecutionTask implements Runnable {

    static final String DELEGATE_TOOL = "delegate_subagent";
    private static final int MAX_GLOBAL_SUBAGENT_BATCHES = 4;
    // Long runs keep a bounded working set: the task plus the most recent turns.
    private static final int MAX_MESSAGES = 256;
    private static final int KEEP_RECENT_MESSAGES = 192;
    static final int MAX_RESULT_LENGTH = 32768;
    // Tool-call arguments are JSON, so tool-enabled turns ask for a JSON object.
    // One shared permit set bounds concurrent parent batches across every run.
    static final Semaphore SUBAGENT_CAPACITY =
        new Semaphore(MAX_GLOBAL_SUBAGENT_BATCHES);
    static final SubagentListener IGNORED_LISTENER = new IgnoredSubagentListener();

    final AgentRequest request;
    final AgentStore store;
    final AgentListener listener;
    final CacheMetrics metrics;
    private final AgentRun initialRun;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile InferenceHandle handle;
    volatile AgentRun run;
    volatile SubagentManager subagentManager;
    private long eventSequence;
    private AgentPlan plan;
    AgentBudget budget;
    private String activeStepId;
    private final HashSet<String> completedStepIds = new HashSet<String>();
    private final HashSet<String> rebuiltKeys = new HashSet<String>();
    private final java.util.LinkedHashMap<String, String> executedResults =
        new java.util.LinkedHashMap<String, String>();
    private final ArrayList<ChatMessage> resumedHistory = new ArrayList<ChatMessage>();
    DelegationSummary recoveredDelegation;
    DelegationSummary lastDelegationSummary;
    private CacheKeyPlan previousCacheKeyPlan = CacheKeyPlan.empty();
    private int lastMessageCount;
    private AgentDelegation delegation;

    private AgentDelegation delegation() {
        if (delegation == null) {
            delegation = new AgentDelegation(this);
        }
        return delegation;
    }

    public AgentExecutionTask(AgentRequest requestValue, AgentStore storeValue,
                              AgentListener listenerValue, CacheMetrics metricsValue) {
        this(requestValue, storeValue, listenerValue, metricsValue, null);
    }

    /**
     * Uses a run that was already created and saved by the caller. Passing it here
     * stops the task from creating a second run for the same request.
     */
    public AgentExecutionTask(AgentRequest requestValue, AgentStore storeValue,
                              AgentListener listenerValue, CacheMetrics metricsValue,
                              AgentRun existingRun) {
        this.request = requestValue;
        this.store = storeValue;
        this.listener = listenerValue;
        this.metrics = metricsValue;
        this.initialRun = existingRun;
    }

    public void cancel() {
        cancelled.set(true);
        InferenceHandle current = handle;
        if (current != null) {
            current.cancel();
        }
        SubagentManager manager = subagentManager;
        if (manager != null) {
            manager.cancelAll();
        }
    }

    public AgentRun getRun() {
        return run;
    }

    public void run() {
        if (!prepareRun()) {
            return;
        }

        plan = AgentPlan.loadFromMetadata(run.getMetadataJson());
        // One event-log pass rebuilds both the executed tool keys and completed plan steps.
        Set<String> executedKeys = loadResumeState();
        if (plan == null && request.getResumeRun() != null) {
            // A resume cannot ask the model to restate a plan that may already exist.
            ensurePlan("");
        }

        ArrayList<ChatMessage> messages = initialMessages();

        int iteration = 0;
        int executedIterations = 0;
        int toolCalls = 0;
        long deadline = System.currentTimeMillis() + (long) budget.getTimeoutSeconds() * 1000L;
        int startIteration = resumeIteration();
        if (!moveTo(AgentState.CREATED, AgentState.QUEUED)) {
            return;
        }
        if (!moveTo(AgentState.QUEUED, AgentState.PLANNING)) {
            return;
        }
        emitEvent("plan", "{\"iteration\":" + startIteration + "}");

        while (executedIterations < budget.getMaxIterations()) {
            if (stopRequested(deadline, iteration)) {
                return;
            }
            iteration++;
            if (iteration <= startIteration && executedKeys.size() > 0) {
                continue;
            }
            executedIterations++;
            // A denied call leaves the run in WAITING_FOR_MODEL; the next turn is still valid.
            if (!ensureWaiting()) {
                return;
            }
            int nextToolCalls = runTurn(messages, executedKeys, iteration,
                executedIterations, toolCalls, deadline);
            if (nextToolCalls < 0) {
                return;
            }
            toolCalls = nextToolCalls;
        }
        fail("Iteration budget exhausted");
    }

    private boolean prepareRun() {
        if (request.getAdapter() == null || request.getAccount() == null) {
            fail("An adapter and an account are required");
            return false;
        }
        AgentBudget budget = request.getBudget();
        if (budget == null) {
            budget = new AgentBudget();
        }
        this.budget = budget;
        run = initialRun != null ? initialRun : request.getResumeRun();
        if (run == null) {
            run = new AgentRun();
            run.setParentRunId(request.getParentRunId());
            run.setWorkspace(request.getWorkspace());
            run.setProviderAccountId(request.getAccount().getId());
            run.setModelId(request.getModelId());
            run.setHarnessId("native");
            run.setTask(request.getTask());
        }
        run.setUpdatedAt(System.currentTimeMillis());
        store.saveRun(run);
        listener.onState(run);
        return true;
    }

    private ArrayList<ChatMessage> initialMessages() {
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        ChatMessage first = new ChatMessage();
        first.setRole("user");
        first.setText(request.getTask() == null ? "" : request.getTask());
        messages.add(first);
        // Replay the persisted conversation so a resumed model keeps its working context.
        messages.addAll(resumedHistory);
        return messages;
    }

    private boolean stopRequested(long deadline, int iteration) {
        if (!cancelled.get() && System.currentTimeMillis() <= deadline) {
            return false;
        }
        moveTo(AgentState.CANCELLED);
        emitEvent("cancelled", "{\"iteration\":" + iteration + "}");
        listener.onComplete(run);
        return true;
    }

    private boolean ensureWaiting() {
        return run.getState() == AgentState.WAITING_FOR_MODEL
            || moveTo(AgentState.WAITING_FOR_MODEL);
    }

    private InferenceRequest buildInference(ArrayList<ChatMessage> messages) {
        String toolsJson = toolSchemas();
        ContextBuilder builder = request.getTokenizers() == null
            ? new ContextBuilder()
            : new ContextBuilder(request.getTokenizers(), request.getModelId());
        String workspaceInstruction = "Workspace: " + safe(request.getWorkspace());
        if (plan != null) {
            // The plan skeleton is stable for the run; live status stays in messages.
            workspaceInstruction += "\nPLAN\n" + plan.summary();
        }
        String summary = "";
        if (messages.size() > 12) {
            IncrementalSummarizer summarizer = new IncrementalSummarizer(builder.adapter(), 256);
            summary = summarizer.summaryFor(messages, 256);
        }
        String systemInstruction = agentInstructions();
        ContextRequest contextRequest = new ContextRequest();
        contextRequest.setSystemInstruction(systemInstruction);
        contextRequest.setWorkspaceInstruction(workspaceInstruction);
        contextRequest.setToolsJson(toolsJson);
        contextRequest.setSummary(summary);
        contextRequest.setHistory(messages);
        contextRequest.setMaxContextTokens(budget.getMaxOutputTokens() * 4);
        ContextSnapshot context = builder.build(contextRequest);
        CacheKeyPlan keyPlan = CacheKeyPlan.derive(previousCacheKeyPlan,
            request.getAccount().getProviderId(), request.getModelId(),
            systemInstruction, toolsJson, safe(request.getWorkspace()));
        previousCacheKeyPlan = keyPlan;
        metrics.recordKeyPlan(keyPlan);
        InferenceRequest inference = new InferenceRequest();
        inference.setAccount(request.getAccount());
        inference.setModelId(request.getModelId());
        inference.setBaseUrl(request.getAccount().getEndpoint());
        inference.setSystemInstruction(context.getPrefix());
        inference.setToolsJson(toolsJson);
        inference.setMaxTokens(budget.getMaxOutputTokens());
        inference.setStreaming(true);
        inference.setCachePrefix(true);
        // why: forcing a JSON response format can break native tool calling; it stays opt-in.
        for (int index = 0; index < context.getMessages().size(); index++) {
            String message = context.getMessages().get(index);
            String role = "user";
            if (message.startsWith("assistant: ")) {
                role = "assistant";
            }
            inference.getMessages().add(new RequestMessage(role,
                message.substring(Math.min(message.indexOf(':') + 2, message.length()))));
        }
        return inference;
    }

    private InferenceCollector awaitModel(InferenceRequest inference) {
        InferenceCollector collector = new InferenceCollector();
        handle = request.getAdapter().execute(inference, collector);
        boolean finished = false;
        try {
            finished = collector.await(budget.getTimeoutSeconds());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            fail("Interrupted while waiting for the model");
            return null; // why: the run already failed while waiting
        }
        if (cancelled.get()) {
            moveTo(AgentState.CANCELLED);
            listener.onComplete(run);
            return null; // why: the run was cancelled
        }
        if (!finished || collector.getErrorMessage() != null) {
            fail(collector.getErrorMessage() == null ? "Model request timed out"
                : collector.getErrorMessage());
            return null; // why: the model turn failed or timed out
        }
        TokenUsage usage = collector.getUsage();
        if (usage != null) {
            metrics.record(usage);
            // Kept on the run so cost is queryable without scanning events.
            RunAccounting.addUsage(run, usage);
        }
        return collector;
    }

    private void recordAnswer(String answer, ArrayList<ChatMessage> messages) {
        if (answer.length() > 0) {
            ChatMessage assistant = new ChatMessage();
            assistant.setRole("assistant");
            assistant.setText(answer);
            messages.add(assistant);
            emitEvent("assistant", "{\"text\":" + quote(answer) + "}");
            listener.onOutput(answer);
        }
        if (plan == null) {
            ensurePlan(answer);
        }
        beginNextStep();
    }

    private void finishRun(int iteration, String answer) {
        // No tool call means the model is done; close the active step first.
        if (activeStepId != null) {
            completeActiveStep(true);
        }
        if (!moveTo(AgentState.COMPLETED)) {
            return;
        }
        saveCheckpoint(iteration, "", lastDelegationSummary);
        emitEvent("completed", "{\"answer\":" + quote(answer) + "}");
        listener.onComplete(run);
    }

    /** Runs one model turn; returns -1 to stop, otherwise the updated tool-call count. */
    private int runTurn(ArrayList<ChatMessage> messages, Set<String> executedKeys,
            int iteration, int executedIterations, int toolCalls, long deadline) {
        InferenceRequest inference = buildInference(messages);
        InferenceCollector collector = awaitModel(inference);
        if (collector == null) {
            return -1;
        }
        String answer = collector.getText();
        recordAnswer(answer, messages);
        List<ToolInvocation> calls = AgentJson.extractCalls(collector.getToolText());
        if (calls.isEmpty()) {
            finishRun(iteration, answer);
            return -1;
        }
        ToolBatch batch = runToolCalls(calls, messages, executedKeys, toolCalls);
        if (batch == null) {
            return -1;
        }
        if (!delegation().handleDelegations(batch.delegations, batch.delegationKeys, messages,
                executedIterations, batch.calls, deadline, iteration)) {
            return -1;
        }
        saveCheckpoint(iteration, "tool", lastDelegationSummary);
        emitEvent("checkpoint", "{\"iteration\":" + iteration + "}");
        completeActiveStep(batch.succeeded);
        trimMessages(messages);
        return batch.calls;
    }

    /** Runs every call; returns null when the tool-call budget is exhausted. */
    private ToolBatch runToolCalls(List<ToolInvocation> calls, ArrayList<ChatMessage> messages,
            Set<String> executedKeys, int toolCalls) {
        ToolBatch batch = new ToolBatch();
        batch.calls = toolCalls;
        for (int index = 0; index < calls.size(); index++) {
            ToolInvocation call = calls.get(index);
            batch.calls++;
            if (batch.calls > budget.getMaxToolCalls()) {
                fail("Tool-call budget exhausted");
                return null; // why: the tool-call budget is spent
            }
            // The key excludes iteration so a resumed run cannot repeat the same call.
            String key = key(run.getId().toString() + ":" + call.getName() + ":"
                + call.getArguments());
            if (executedKeys.contains(key)) {
                replayStored(messages, key, call);
                continue;
            }
            executedKeys.add(key);
            if (DELEGATE_TOOL.equals(call.getName())) {
                batch.delegations.add(call);
                batch.delegationKeys.add(key);
                continue;
            }
            ToolOutcome outcome = delegation().authorizeAndExecute(call, request.getWorkspace());
            addToolMessage(messages, call.getName(), outcome.text, key);
            if (!outcome.ok) {
                batch.succeeded = false;
            }
        }
        return batch;
    }

    private void replayStored(ArrayList<ChatMessage> messages, String key, ToolInvocation call) {
        emitEvent("skipped_duplicate", "{\"key\":\"" + key + "\"}");
        // Give the model the stored result so it does not retry the same call.
        if (rebuiltKeys.contains(key)) {
            return;
        }
        String stored = executedResults.get(key);
        if (stored == null && DELEGATE_TOOL.equals(call.getName())) {
            if (recoveredDelegation != null) {
                // No child is replayed; the checkpoint summary answers the call.
                stored = DELEGATE_TOOL + ": " + delegation().recoveredText();
            } else {
                // why: the child may have run before a crash; never repeat it.
                stored = DELEGATE_TOOL + ": prior delegated work was "
                    + "interrupted; its result is unknown and was not repeated";
            }
        }
        if (stored != null) {
            ChatMessage replay = new ChatMessage();
            replay.setRole("tool");
            replay.setText(stored);
            messages.add(replay);
        }
    }


    void addToolMessage(ArrayList<ChatMessage> messages, String tool,
                                String result, String key) {
        ChatMessage toolMessage = new ChatMessage();
        toolMessage.setRole("tool");
        toolMessage.setText(tool + ": " + result);
        messages.add(toolMessage);
        emitEvent("tool_result", "{\"key\":\"" + key + "\",\"tool\":"
            + quote(tool) + ",\"result\":" + quote(result) + "}");
    }

    boolean isOutside(String workspace, String path) {
        if (path == null || path.length() == 0) {
            return false;
        }
        if (workspace == null || workspace.length() == 0) {
            return true;
        }
        try {
            java.nio.file.Path root = java.nio.file.Paths.get(workspace).toRealPath();
            java.nio.file.Path candidate = java.nio.file.Paths.get(path);
            if (!candidate.isAbsolute()) {
                candidate = root.resolve(path);
            }
            return !candidate.normalize().toAbsolutePath().startsWith(root);
        } catch (Exception error) {
            return true;
        }
    }

    private String toolSchemas() {
        StringBuilder builder = new StringBuilder("[");
        String protocol = request.getAdapter().descriptor().getProtocol();
        boolean first = true;
        if (request.getTools() != null) {
            List<Tool> tools = request.getTools().all();
            for (int index = 0; index < tools.size(); index++) {
                if (!first) {
                    builder.append(',');
                }
                first = false;
                Tool tool = tools.get(index);
                try {
                    builder.append(ToolSchemaBuilder.definition(protocol, tool.name(),
                        tool.description(), tool.inputSchemaJson()));
                } catch (java.io.IOException error) {
                    throw new IllegalStateException("A native tool schema is invalid", error);
                }
            }
        }
        if (!first) {
            builder.append(',');
        }
        String delegateSchema = "{\"type\":\"object\",\"properties\":{"
            + "\"task\":{\"type\":\"string\"},\"model_id\":{\"type\":\"string\"},"
            + "\"max_iterations\":{\"type\":\"string\"},"
            + "\"timeout_seconds\":{\"type\":\"string\"},"
            + "\"max_output_tokens\":{\"type\":\"string\"},"
            + "\"max_tool_calls\":{\"type\":\"string\"}},\"required\":[\"task\"]}";
        String description = "Delegate one bounded subtask to an independent child agent "
            + "and receive its aggregated result. Depth is limited to two and concurrency "
            + "is bounded.";
        try {
            builder.append(ToolSchemaBuilder.definition(protocol, DELEGATE_TOOL,
                description, delegateSchema));
        } catch (java.io.IOException error) {
            throw new IllegalStateException("The subagent tool schema is invalid", error);
        }
        return builder.append(']').toString();
    }

    private String agentInstructions() {
        return "You are Tetherolide's native agent. Work in the stated workspace. "
            + "On your first response, " + AgentPlanner.PLAN_CONTRACT
            + " If no valid plan is returned, a bounded fallback plan is used. "
            + "Follow the plan in dependency order: do not begin a step before its "
            + "dependencies are complete, and report progress through the tools. "
            + "Use delegate_subagent for bounded independent subtasks. "
            + "Never print credentials. Verify your work and finish with a concise summary.";
    }

    boolean moveTo(AgentState next) {
        return moveTo(run.getState(), next);
    }

    boolean moveTo(AgentState current, AgentState next) {
        if (!current.canTransitionTo(next)) {
            // fail() sets FAILED directly, so an invalid transition can never recurse.
            fail("Invalid state transition " + current.name() + " -> " + next.name());
            return false;
        }
        run.setState(next);
        run.setUpdatedAt(System.currentTimeMillis());
        store.saveRun(run);
        listener.onState(run);
        return true;
    }

    void saveCheckpoint(int iteration, String staging) {
        saveCheckpoint(iteration, staging, null);
    }

    /**
     * Persists the iteration checkpoint. A delegation summary rides along so a
     * restart can rebuild the delegated result from the checkpoint alone.
     */
    void saveCheckpoint(int iteration, String staging, DelegationSummary delegation) {
        Checkpoint checkpoint = new Checkpoint();
        checkpoint.setRunId(run.getId());
        checkpoint.setSequence(iteration);
        StringBuilder stateJson = new StringBuilder("{\"iteration\":").append(iteration);
        stateJson.append(",\"staging\":").append(quote(staging));
        if (delegation != null) {
            stateJson.append(',').append(quote(DelegationSummary.CHECKPOINT_KEY))
                .append(':').append(quote(delegation.toJson()));
        }
        checkpoint.setStateJson(stateJson.append('}').toString());
        checkpoint.setIdempotencyKey(key(run.getId().toString() + ":checkpoint:" + iteration
            + ":" + staging));
        store.saveCheckpoint(checkpoint);
        run.setCheckpointId(checkpoint.getId());
        store.saveRun(run);
    }

    private int resumeIteration() {
        Checkpoint checkpoint = store.loadLatestCheckpoint(run.getId());
        if (checkpoint == null) {
            return 0;
        }
        int value = AgentJson.number(checkpoint.getStateJson(), "iteration");
        return value < 0 ? 0 : value;
    }

    private Set<String> loadResumeState() {
        HashSet<String> keys = new HashSet<String>();
        List<AgentEvent> events = store.loadEvents(run.getId());
        for (int index = 0; index < events.size(); index++) {
            applyResumeEvent(events.get(index), keys);
        }
        trimResumedHistory();
        recoverDelegation();
        if (plan == null) {
            return keys;
        }
        reconcilePlan();
        return keys;
    }

    private void applyResumeEvent(AgentEvent event, HashSet<String> keys) {
        String payload = event.getPayloadJson();
        String type = event.getEventType();
        // Rebuild the model's working context from the persisted event log.
        if ("assistant".equals(type)) {
            String text = AgentJson.field(payload, "text");
            if (text.length() > 0) {
                ChatMessage assistant = new ChatMessage();
                assistant.setRole("assistant");
                assistant.setText(text);
                resumedHistory.add(assistant);
            }
        } else if ("tool_result".equals(type)) {
            String storedKey = AgentJson.field(payload, "key");
            if (storedKey.length() > 0) {
                String stored = AgentJson.field(payload, "tool") + ": "
                    + AgentJson.field(payload, "result");
                executedResults.put(storedKey, stored);
                rebuiltKeys.add(storedKey);
                ChatMessage toolMessage = new ChatMessage();
                toolMessage.setRole("tool");
                toolMessage.setText(stored);
                resumedHistory.add(toolMessage);
            }
        }
        int position = payload.indexOf("\"key\":\"");
        if (position >= 0) {
            int start = position + 7;
            int end = payload.indexOf('"', start);
            if (end > start) {
                keys.add(payload.substring(start, end));
            }
        }
        if ("plan_step_completed".equals(type)) {
            String id = AgentJson.field(payload, "id");
            if (id.length() > 0) {
                completedStepIds.add(id);
            }
        }
    }

    private void reconcilePlan() {
        boolean changed = false;
        List<PlanStep> steps = plan.getSteps();
        for (int index = 0; index < steps.size(); index++) {
            PlanStep step = steps.get(index);
            if (PlanStep.STATUS_COMPLETED.equals(step.getStatus())) {
                completedStepIds.add(step.getId());
            } else if (PlanStep.STATUS_ACTIVE.equals(step.getStatus())) {
                // A step left ACTIVE by a crash would otherwise block its dependents forever.
                if (completedStepIds.contains(step.getId())) {
                    step.setStatus(PlanStep.STATUS_COMPLETED);
                } else {
                    step.setStatus(PlanStep.STATUS_PENDING);
                }
                changed = true;
            }
        }
        if (changed) {
            persistPlan();
        }
    }

    /** Reads the last checkpoint's delegation summary so a restart skips the children. */
    private void recoverDelegation() {
        Checkpoint latest = store.loadLatestCheckpoint(run.getId());
        if (latest == null || latest.getStateJson() == null) {
            return;
        }
        String json = AgentJson.field(latest.getStateJson(), DelegationSummary.CHECKPOINT_KEY);
        if (json.length() == 0) {
            return;
        }
        recoveredDelegation = DelegationSummary.fromJson(json);
        // Keep the summary on later checkpoints so a restart always finds it.
        lastDelegationSummary = recoveredDelegation;
        String state = recoveredDelegation.getAggregateState() == null
            ? "UNKNOWN" : recoveredDelegation.getAggregateState().name();
        emitEvent("delegation_recovered", "{\"state\":" + quote(state)
            + ",\"hash\":" + quote(recoveredDelegation.getAggregateHash())
            + ",\"children\":" + recoveredDelegation.childCount() + "}");
    }

    private void trimResumedHistory() {
        if (resumedHistory.size() <= MAX_MESSAGES) {
            return;
        }
        ArrayList<ChatMessage> recent = new ArrayList<ChatMessage>();
        int start = resumedHistory.size() - KEEP_RECENT_MESSAGES;
        for (int index = start; index < resumedHistory.size(); index++) {
            recent.add(resumedHistory.get(index));
        }
        resumedHistory.clear();
        resumedHistory.addAll(recent);
    }

    /** Keeps the working message list bounded while preserving the original task. */
    private void trimMessages(ArrayList<ChatMessage> messages) {
        if (messages.size() > MAX_MESSAGES) {
            int remove = messages.size() - KEEP_RECENT_MESSAGES;
            for (int index = 0; index < remove; index++) {
                messages.remove(1);
            }
            // Never start the recent window with a tool message whose call was dropped.
            while (messages.size() > 1 && "tool".equals(messages.get(1).getRole())) {
                messages.remove(1);
            }
        }
        lastMessageCount = messages.size();
    }

    /** Package-private probe used by the long-running session test. */
    int retainedMessageCount() {
        return lastMessageCount;
    }

    private void ensurePlan(String modelText) {
        if (plan != null) {
            return;
        }
        AgentPlanner planner = new AgentPlanner();
        plan = planner.plan(request.getTask(), request.getWorkspace(), toolNames(), budget,
            modelText);
        StringBuilder payload = new StringBuilder("{\"version\":");
        payload.append(AgentPlan.VERSION).append(",\"source\":");
        payload.append(quote(plan.getSource())).append(",\"steps\":");
        payload.append(plan.getSteps().size()).append(",\"plan\":");
        payload.append(quote(plan.toJson())).append('}');
        emitEvent("plan_created", payload.toString());
        persistPlan();
    }

    private void persistPlan() {
        run.setMetadataJson(AgentPlan.storeInMetadata(run.getMetadataJson(), plan));
        run.setUpdatedAt(System.currentTimeMillis());
        store.saveRun(run);
    }

    private ArrayList<String> toolNames() {
        ArrayList<String> names = new ArrayList<String>();
        if (request.getTools() != null) {
            List<Tool> tools = request.getTools().all();
            for (int index = 0; index < tools.size(); index++) {
                names.add(tools.get(index).name());
            }
        }
        names.add(DELEGATE_TOOL);
        return names;
    }

    private void beginNextStep() {
        activeStepId = null;
        if (plan == null) {
            return;
        }
        List<PlanStep> steps = plan.getSteps();
        for (int index = 0; index < steps.size(); index++) {
            PlanStep step = steps.get(index);
            if (!PlanStep.STATUS_PENDING.equals(step.getStatus())
                || !dependenciesMet(step)) {
                continue;
            }
            step.setStatus(PlanStep.STATUS_ACTIVE);
            activeStepId = step.getId();
            emitEvent("plan_step_started", stepPayload(step, index));
            persistPlan();
            return;
        }
    }

    private boolean dependenciesMet(PlanStep step) {
        List<String> dependencies = step.getDependsOn();
        for (int index = 0; index < dependencies.size(); index++) {
            if (!completedStepIds.contains(dependencies.get(index))) {
                return false;
            }
        }
        return true;
    }

    private void completeActiveStep(boolean succeeded) {
        if (activeStepId == null || plan == null) {
            return;
        }
        if (!succeeded) {
            failActiveStep();
            return;
        }
        List<PlanStep> steps = plan.getSteps();
        for (int index = 0; index < steps.size(); index++) {
            PlanStep step = steps.get(index);
            if (!activeStepId.equals(step.getId())) {
                continue;
            }
            step.setStatus(PlanStep.STATUS_COMPLETED);
            completedStepIds.add(activeStepId);
            emitEvent("plan_step_completed", stepPayload(step, index));
            persistPlan();
            break;
        }
        activeStepId = null;
    }

    /**
     * A denied, unknown or failed tool call must not satisfy a plan step. The step is
     * recorded as failed and returned to pending so the next turn can retry it.
     */
    private void failActiveStep() {
        List<PlanStep> steps = plan.getSteps();
        for (int index = 0; index < steps.size(); index++) {
            PlanStep step = steps.get(index);
            if (!activeStepId.equals(step.getId())) {
                continue;
            }
            step.setStatus(PlanStep.STATUS_PENDING);
            emitEvent("plan_step_failed", stepPayload(step, index));
            persistPlan();
            break;
        }
        activeStepId = null;
    }

    private String stepPayload(PlanStep step, int index) {
        return "{\"id\":" + quote(step.getId()) + ",\"index\":" + index + "}";
    }

    void emitEvent(String type, String payload) {
        AgentEvent event = new AgentEvent();
        event.setRunId(run.getId());
        event.setSequence(eventSequence++);
        event.setEventType(type);
        event.setPayloadJson(payload);
        store.appendEvent(event);
        listener.onEvent(event);
    }

    void fail(String message) {
        SubagentManager manager = subagentManager;
        if (manager != null) {
            manager.cancelAll();
        }
        // Direct, guarded transition: FAILED is reachable from every live state, and
        // this path must never re-enter moveTo().
        if (run != null && run.getState() != AgentState.FAILED
                && run.getState() != AgentState.CANCELLED
                && run.getState() != AgentState.COMPLETED) {
            run.setState(AgentState.FAILED);
            run.setUpdatedAt(System.currentTimeMillis());
            RunAccounting.recordError(run, message);
            store.saveRun(run);
            listener.onState(run);
            emitEvent("failed", "{\"message\":" + quote(message) + "}");
        }
        listener.onError(message);
    }

    static String quote(String value) {
        if (value == null) {
            return "\"\"";
        }
        StringBuilder builder = new StringBuilder("\"");
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '"' || current == '\\') {
                builder.append('\\').append(current);
            } else if (current == '\n') {
                builder.append("\\n");
            } else if (current == '\r') {
                builder.append("\\r");
            } else if (current == '\t') {
                builder.append("\\t");
            } else {
                builder.append(current);
            }
        }
        return builder.append('"').toString();
    }

    static String safe(String value) {
        return value == null ? "" : value;
    }

    static String key(String value) {
        byte[] bytes = digest(value);
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < bytes.length; index++) {
            String hex = Integer.toHexString(bytes[index] & 0xff);
            if (hex.length() == 1) {
                text.append('0');
            }
            text.append(hex);
        }
        return text.toString();
    }

    static byte[] digest(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
        } catch (Exception error) {
            byte[] fallback = new byte[32];
            byte[] text = Integer.toString(value == null ? 0 : value.hashCode())
                .getBytes(StandardCharsets.UTF_8);
            for (int index = 0; index < fallback.length; index++) {
                fallback[index] = index < text.length ? text[index] : 0;
            }
            return fallback;
        }
    }

    static String bounded(String value, int maximum) {
        if (value == null) {
            return "";
        }
        if (value.length() <= maximum) {
            return value;
        }
        return value.substring(0, maximum);
    }

    static boolean isFileOutput(String toolName) {
        return "write_file".equals(toolName) || "replace_in_file".equals(toolName)
            || "move_file".equals(toolName);
    }

    static String mediaType(String path) {        String lowered = path.toLowerCase(java.util.Locale.ROOT);
        if (lowered.endsWith(".json")) {
            return "application/json";
        }
        if (lowered.endsWith(".md")) {
            return "text/markdown";
        }
        if (lowered.endsWith(".html") || lowered.endsWith(".htm")) {
            return "text/html";
        }
        if (lowered.endsWith(".xml")) {
            return "application/xml";
        }
        return "text/plain";
    }

    /** Tool output plus whether the call actually succeeded. */
    private static class IgnoredSubagentListener implements SubagentListener {

        public void onProgress(UUID childRunId, AgentState state) {
        }

        public void onComplete(SubagentResult result) {
        }
    }
}
