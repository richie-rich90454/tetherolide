package com.tetherolide.agent;

import com.tetherolide.agent.subagent.SubagentListener;
import com.tetherolide.agent.subagent.SubagentManager;
import com.tetherolide.agent.subagent.SubagentRequest;
import com.tetherolide.agent.subagent.SubagentResult;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.context.ContextBuilder;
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
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.RequestMessage;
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

    private static final String DELEGATE_TOOL = "delegate_subagent";
    private static final int MAX_GLOBAL_SUBAGENT_BATCHES = 4;
    // One shared permit set bounds concurrent parent batches across every run.
    private static final Semaphore SUBAGENT_CAPACITY =
        new Semaphore(MAX_GLOBAL_SUBAGENT_BATCHES);
    private static final SubagentListener IGNORED_LISTENER = new IgnoredSubagentListener();

    private final AgentRequest request;
    private final AgentStore store;
    private final AgentListener listener;
    private final CacheMetrics metrics;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile InferenceHandle handle;
    private volatile AgentRun run;
    private volatile SubagentManager subagentManager;
    private long eventSequence;
    private AgentPlan plan;
    private AgentBudget budget;
    private String activeStepId;
    private final HashSet<String> completedStepIds = new HashSet<String>();

    public AgentExecutionTask(AgentRequest requestValue, AgentStore storeValue,
                              AgentListener listenerValue, CacheMetrics metricsValue) {
        this.request = requestValue;
        this.store = storeValue;
        this.listener = listenerValue;
        this.metrics = metricsValue;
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
        if (request.getAdapter() == null || request.getAccount() == null) {
            fail("An adapter and an account are required");
            return;
        }
        AgentBudget budget = request.getBudget();
        if (budget == null) {
            budget = new AgentBudget();
        }
        this.budget = budget;
        run = request.getResumeRun();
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

        plan = AgentPlan.loadFromMetadata(run.getMetadataJson());
        loadCompletedSteps();
        if (plan == null && request.getResumeRun() != null) {
            // A resume cannot ask the model to restate a plan that may already exist.
            ensurePlan("");
        }

        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        ChatMessage first = new ChatMessage();
        first.setRole("user");
        first.setText(request.getTask() == null ? "" : request.getTask());
        messages.add(first);

        Set<String> executedKeys = loadExecutedKeys();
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
            if (cancelled.get() || System.currentTimeMillis() > deadline) {
                moveTo(AgentState.CANCELLED);
                emitEvent("cancelled", "{\"iteration\":" + iteration + "}");
                listener.onComplete(run);
                return;
            }
            iteration++;
            if (iteration <= startIteration && executedKeys.size() > 0) {
                continue;
            }
            executedIterations++;
            // A denied call leaves the run in WAITING_FOR_MODEL; the next turn is still valid.
            if (run.getState() != AgentState.WAITING_FOR_MODEL
                    && !moveTo(AgentState.WAITING_FOR_MODEL)) {
                return;
            }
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
            ContextSnapshot context = builder.build(agentInstructions(),
                workspaceInstruction, toolsJson, summary, null, messages,
                budget.getMaxOutputTokens() * 4);
            InferenceRequest inference = new InferenceRequest();
            inference.setAccount(request.getAccount());
            inference.setModelId(request.getModelId());
            inference.setBaseUrl(request.getAccount().getEndpoint());
            inference.setSystemInstruction(context.getPrefix());
            inference.setToolsJson(toolsJson);
            inference.setMaxTokens(budget.getMaxOutputTokens());
            inference.setStreaming(true);
            inference.setCachePrefix(true);
            for (int index = 0; index < context.getMessages().size(); index++) {
                String message = context.getMessages().get(index);
                String role = "user";
                if (message.startsWith("assistant: ")) {
                    role = "assistant";
                }
                inference.getMessages().add(new RequestMessage(role,
                    message.substring(Math.min(message.indexOf(':') + 2, message.length()))));
            }

            InferenceCollector collector = new InferenceCollector();
            handle = request.getAdapter().execute(inference, collector);
            boolean finished = false;
            try {
                finished = collector.await(budget.getTimeoutSeconds());
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                fail("Interrupted while waiting for the model");
                return;
            }
            if (cancelled.get()) {
                moveTo(AgentState.CANCELLED);
                listener.onComplete(run);
                return;
            }
            if (!finished || collector.getErrorMessage() != null) {
                fail(collector.getErrorMessage() == null ? "Model request timed out"
                    : collector.getErrorMessage());
                return;
            }
            TokenUsage usage = collector.getUsage();
            if (usage != null) {
                metrics.record(usage);
            }
            String answer = collector.getText();
            if (answer.length() > 0) {
                ChatMessage assistant = new ChatMessage();
                assistant.setRole("assistant");
                assistant.setText(answer);
                messages.add(assistant);
                listener.onOutput(answer);
            }

            if (plan == null) {
                ensurePlan(answer);
            }
            beginNextStep();

            List<ToolInvocation> calls = AgentJson.extractCalls(collector.getToolText());
            if (calls.isEmpty()) {
                // No tool call means the model is done; close the active step first.
                if (activeStepId != null) {
                    completeActiveStep();
                }
                if (!moveTo(AgentState.COMPLETED)) {
                    return;
                }
                saveCheckpoint(iteration, "");
                emitEvent("completed", "{\"answer\":" + quote(answer) + "}");
                listener.onComplete(run);
                return;
            }
            ArrayList<ToolInvocation> delegations = new ArrayList<ToolInvocation>();
            ArrayList<String> delegationKeys = new ArrayList<String>();
            for (int index = 0; index < calls.size(); index++) {
                ToolInvocation call = calls.get(index);
                toolCalls++;
                if (toolCalls > budget.getMaxToolCalls()) {
                    fail("Tool-call budget exhausted");
                    return;
                }
                // The key excludes iteration so a resumed run cannot repeat the same call.
                String key = key(run.getId().toString() + ":" + call.getName() + ":"
                    + call.getArguments());
                if (executedKeys.contains(key)) {
                    emitEvent("skipped_duplicate", "{\"key\":\"" + key + "\"}");
                    continue;
                }
                executedKeys.add(key);
                if (DELEGATE_TOOL.equals(call.getName())) {
                    delegations.add(call);
                    delegationKeys.add(key);
                    continue;
                }
                String result = authorizeAndExecute(call, request.getWorkspace());
                addToolMessage(messages, call.getName(), result, key);
            }
            if (delegations.size() > 0) {
                SubagentResult aggregate = delegateBatch(delegations, budget);
                String result = formatAggregate(aggregate);
                for (int index = 0; index < delegationKeys.size(); index++) {
                    addToolMessage(messages, DELEGATE_TOOL, result, delegationKeys.get(index));
                }
                if (aggregate.getState() == AgentState.FAILED) {
                    fail("Delegation failed: " + safe(aggregate.getError()));
                    return;
                }
                if (aggregate.getState() == AgentState.CANCELLED) {
                    if (moveTo(AgentState.CANCELLED)) {
                        listener.onComplete(run);
                    }
                    return;
                }
            }
            saveCheckpoint(iteration, "tool");
            emitEvent("checkpoint", "{\"iteration\":" + iteration + "}");
            completeActiveStep();
        }
        fail("Iteration budget exhausted");
    }

    private String authorizeAndExecute(ToolInvocation call, String workspace) {
        String denial = authorize(call, workspace);
        if (denial != null) {
            return denial;
        }
        Tool tool = request.getTools() == null ? null : request.getTools().find(call.getName());
        if (tool == null) {
            return "unknown tool: " + call.getName();
        }
        ToolResult result;
        try {
            result = tool.execute(call.getArguments());
        } catch (RuntimeException error) {
            return "error: " + ErrorText.safe(error.getMessage(), "tool failed");
        }
        if (!result.isOk()) {
            return "error: " + ErrorText.safe(result.getError(), "tool failed");
        }
        String output = result.getOutput();
        if (output.length() > 32768) {
            output = output.substring(0, 32768) + "\n[output truncated]";
        }
        return output;
    }

    // Returns null when allowed, otherwise the denial text to report to the model.
    private String authorize(ToolInvocation call, String workspace) {
        PermissionRequest permission = new PermissionRequest();
        permission.setWorkspace(workspace == null ? "" : workspace);
        permission.setAgentId(Ids.text(run.getId()));
        permission.setTool(call.getName());
        permission.setOperation(operationName(call.getName()));
        String path = AgentJson.field(call.getArguments(), "path");
        if (path.length() == 0) {
            path = AgentJson.field(call.getArguments(), "file_path");
        }
        permission.setPath(path);
        permission.setCommand(AgentJson.field(call.getArguments(), "command"));
        permission.setOutsideWorkspace(isOutside(workspace, path));
        permission.setDestructive("delete_file".equals(call.getName())
            || "move_file".equals(call.getName()));
        PermissionOutcome outcome = PermissionOutcome.DENY;
        PermissionEngine engine = request.getPermissions();
        if (engine != null) {
            PermissionDecision decision = engine.evaluate(permission);
            outcome = decision.getOutcome();
            engine.record(permission, decision);
            emitEvent("permission", "{\"tool\":" + quote(call.getName())
                + ",\"outcome\":\"" + outcome.name() + "\",\"reason\":"
                + quote(decision.getReason()) + "}");
        }
        boolean allowed = outcome == PermissionOutcome.ALLOW
            || outcome == PermissionOutcome.ALLOW_ONCE
            || outcome == PermissionOutcome.ALLOW_WITHIN_SCOPE;
        if (outcome == PermissionOutcome.ASK) {
            moveTo(AgentState.WAITING_FOR_APPROVAL);
            allowed = request.getApprovals() != null && request.getApprovals().approve(permission);
        }
        if (!allowed) {
            return "denied by permission policy (" + outcome.name() + ")";
        }
        if (!ensureExecuting()) {
            return "invalid state transition";
        }
        return null;
    }

    private boolean ensureExecuting() {
        if (run.getState() == AgentState.EXECUTING) {
            return true;
        }
        return moveTo(AgentState.EXECUTING);
    }

    private SubagentResult delegateBatch(ArrayList<ToolInvocation> delegations,
                                         AgentBudget parentBudget) {
        String denial = authorize(delegations.get(0), request.getWorkspace());
        if (denial != null) {
            emitEvent("delegation_denied", "{\"reason\":" + quote(denial) + "}");
            return messageResult(denial);
        }
        if (!SUBAGENT_CAPACITY.tryAcquire()) {
            emitEvent("delegation_denied", "{\"reason\":\"global subagent capacity exhausted\"}");
            return messageResult("global subagent capacity exhausted");
        }
        SubagentManager manager = null;
        try {
            manager = new SubagentManager(store, metrics, parentBudget);
            subagentManager = manager;
            int depth = currentDepth() + 1;
            for (int index = 0; index < delegations.size(); index++) {
                ToolInvocation call = delegations.get(index);
                SubagentRequest child = buildSubagentRequest(call, depth, parentBudget);
                String task = child.getTask() == null ? "" : child.getTask();
                if (task.length() == 0) {
                    emitEvent("delegation_rejected", "{\"reason\":\"a task is required\"}");
                    continue;
                }
                UUID childId = manager.submit(child, IGNORED_LISTENER);
                if (childId != null) {
                    emitEvent("delegation_submitted", "{\"parent\":"
                        + quote(Ids.text(run.getId())) + ",\"child\":"
                        + quote(Ids.text(childId)) + ",\"depth\":" + depth
                        + ",\"task\":" + quote(task) + "}");
                }
            }
            if (!manager.waitForIdle(parentBudget.getTimeoutSeconds())) {
                manager.cancelAll();
                return messageResult("subagent batch timed out");
            }
            SubagentResult aggregate = manager.aggregate(run.getId(), request.getTask());
            emitEvent("delegation_aggregated", "{\"parent\":"
                + quote(Ids.text(run.getId())) + ",\"state\":"
                + quote(aggregate.getState() == null ? "UNKNOWN" : aggregate.getState().name())
                + ",\"children\":" + delegations.size() + "}");
            return aggregate;
        } finally {
            subagentManager = null;
            if (manager != null) {
                manager.shutdown();
            }
            SUBAGENT_CAPACITY.release();
        }
    }

    private SubagentRequest buildSubagentRequest(ToolInvocation call, int depth,
                                                 AgentBudget parentBudget) {
        SubagentRequest child = new SubagentRequest();
        child.setParentRunId(run.getId());
        child.setWorkspace(request.getWorkspace());
        child.setAccount(request.getAccount());
        String modelId = AgentJson.field(call.getArguments(), "model_id");
        child.setModelId(modelId.length() > 0 ? modelId : request.getModelId());
        child.setAdapter(request.getAdapter());
        child.setTools(request.getTools());
        child.setPermissions(request.getPermissions());
        child.setApprovals(request.getApprovals());
        child.setBudget(parseBudget(call.getArguments(), parentBudget));
        child.setDepth(depth);
        child.setTask(AgentJson.field(call.getArguments(), "task"));
        return child;
    }

    private AgentBudget parseBudget(String arguments, AgentBudget parentBudget) {
        AgentBudget result = new AgentBudget();
        result.setMaxIterations(intField(arguments, "max_iterations",
            parentBudget.getMaxIterations()));
        result.setTimeoutSeconds(intField(arguments, "timeout_seconds",
            parentBudget.getTimeoutSeconds()));
        result.setMaxOutputTokens(intField(arguments, "max_output_tokens",
            parentBudget.getMaxOutputTokens()));
        result.setMaxToolCalls(intField(arguments, "max_tool_calls",
            parentBudget.getMaxToolCalls()));
        return result;
    }

    private int intField(String arguments, String key, int fallback) {
        String value = AgentJson.field(arguments, key);
        if (value.length() == 0) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    private int currentDepth() {
        String value = AgentJson.field(run.getMetadataJson(), "depth");
        if (value.length() == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private SubagentResult messageResult(String message) {
        SubagentResult result = new SubagentResult();
        result.setChildRunId(run.getId());
        result.setTask(request.getTask());
        result.setOutput(message);
        result.setState(AgentState.COMPLETED);
        return result;
    }

    private String formatAggregate(SubagentResult aggregate) {
        if (aggregate == null) {
            return "delegation produced no result";
        }
        StringBuilder text = new StringBuilder("state=");
        text.append(aggregate.getState() == null ? "UNKNOWN" : aggregate.getState().name());
        String error = aggregate.getError();
        if (error != null && error.length() > 0) {
            text.append(" error=").append(error);
        }
        text.append('\n').append(safe(aggregate.getOutput()));
        if (text.length() > 32768) {
            return text.substring(0, 32768) + "\n[output truncated]";
        }
        return text.toString();
    }

    private void addToolMessage(ArrayList<ChatMessage> messages, String tool,
                                String result, String key) {
        ChatMessage toolMessage = new ChatMessage();
        toolMessage.setRole("tool");
        toolMessage.setText(tool + ": " + result);
        messages.add(toolMessage);
        emitEvent("tool_result", "{\"key\":\"" + key + "\",\"tool\":"
            + quote(tool) + ",\"result\":" + quote(result) + "}");
    }

    private String operationName(String tool) {
        if (DELEGATE_TOOL.equals(tool)) {
            return "delegate";
        }
        if (tool.startsWith("read") || tool.startsWith("list") || tool.startsWith("search")) {
            return "read";
        }
        if ("git".equals(tool)) {
            return "inspect";
        }
        if ("run_command".equals(tool)) {
            return "execute";
        }
        if ("delete_file".equals(tool)) {
            return "delete";
        }
        return "write";
    }

    private boolean isOutside(String workspace, String path) {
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
        boolean first = true;
        if (request.getTools() != null) {
            List<Tool> tools = request.getTools().all();
            for (int index = 0; index < tools.size(); index++) {
                if (!first) {
                    builder.append(',');
                }
                first = false;
                Tool tool = tools.get(index);
                builder.append("{\"name\":").append(quote(tool.name()))
                    .append(",\"description\":").append(quote(tool.description()))
                    .append(",\"parameters\":{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"},\"command\":{\"type\":\"string\"},\"arguments\":{\"type\":\"string\"}}}}");
            }
        }
        if (!first) {
            builder.append(',');
        }
        builder.append("{\"name\":\"").append(DELEGATE_TOOL)
            .append("\",\"description\":\"Delegate one bounded subtask to an independent child "
            + "agent and receive its aggregated result. Depth is limited to two and "
            + "concurrency is bounded.\",\"parameters\":{\"type\":\"object\","
            + "\"properties\":{\"task\":{\"type\":\"string\"},\"model_id\":{\"type\":\"string\"},"
            + "\"max_iterations\":{\"type\":\"string\"},\"timeout_seconds\":{\"type\":\"string\"},"
            + "\"max_output_tokens\":{\"type\":\"string\"},\"max_tool_calls\":{\"type\":\"string\"}},"
            + "\"required\":[\"task\"]}}");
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

    private boolean moveTo(AgentState next) {
        return moveTo(run.getState(), next);
    }

    private boolean moveTo(AgentState current, AgentState next) {
        if (!current.canTransitionTo(next)) {
            fail("Invalid state transition " + current.name() + " -> " + next.name());
            return false;
        }
        run.setState(next);
        run.setUpdatedAt(System.currentTimeMillis());
        store.saveRun(run);
        listener.onState(run);
        return true;
    }

    private void saveCheckpoint(int iteration, String staging) {
        Checkpoint checkpoint = new Checkpoint();
        checkpoint.setRunId(run.getId());
        checkpoint.setSequence(iteration);
        checkpoint.setStateJson("{\"iteration\":" + iteration + ",\"staging\":"
            + quote(staging) + "}");
        checkpoint.setIdempotencyKey(key(run.getId().toString() + ":checkpoint:" + iteration));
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

    private Set<String> loadExecutedKeys() {
        HashSet<String> keys = new HashSet<String>();
        List<AgentEvent> events = store.loadEvents(run.getId());
        for (int index = 0; index < events.size(); index++) {
            String payload = events.get(index).getPayloadJson();
            int position = payload.indexOf("\"key\":\"");
            if (position >= 0) {
                int start = position + 7;
                int end = payload.indexOf('"', start);
                if (end > start) {
                    keys.add(payload.substring(start, end));
                }
            }
        }
        return keys;
    }

    private void loadCompletedSteps() {
        List<AgentEvent> events = store.loadEvents(run.getId());
        for (int index = 0; index < events.size(); index++) {
            AgentEvent event = events.get(index);
            if (!"plan_step_completed".equals(event.getEventType())) {
                continue;
            }
            String id = AgentJson.field(event.getPayloadJson(), "id");
            if (id.length() > 0) {
                completedStepIds.add(id);
            }
        }
        if (plan == null) {
            return;
        }
        List<PlanStep> steps = plan.getSteps();
        for (int index = 0; index < steps.size(); index++) {
            PlanStep step = steps.get(index);
            if (PlanStep.STATUS_COMPLETED.equals(step.getStatus())) {
                completedStepIds.add(step.getId());
            }
        }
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

    private void completeActiveStep() {
        if (activeStepId == null || plan == null) {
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

    private String stepPayload(PlanStep step, int index) {
        return "{\"id\":" + quote(step.getId()) + ",\"index\":" + index + "}";
    }

    private void emitEvent(String type, String payload) {
        AgentEvent event = new AgentEvent();
        event.setRunId(run.getId());
        event.setSequence(eventSequence++);
        event.setEventType(type);
        event.setPayloadJson(payload);
        store.appendEvent(event);
        listener.onEvent(event);
    }

    private void fail(String message) {
        SubagentManager manager = subagentManager;
        if (manager != null) {
            manager.cancelAll();
        }
        if (run != null && moveTo(AgentState.FAILED)) {
            emitEvent("failed", "{\"message\":" + quote(message) + "}");
        }
        listener.onError(message);
    }

    private static String quote(String value) {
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

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String key(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder text = new StringBuilder();
            for (int index = 0; index < bytes.length; index++) {
                String hex = Integer.toHexString(bytes[index] & 0xff);
                if (hex.length() == 1) {
                    text.append('0');
                }
                text.append(hex);
            }
            return text.toString();
        } catch (Exception error) {
            return Integer.toString(value.hashCode());
        }
    }

    private static class IgnoredSubagentListener implements SubagentListener {

        public void onProgress(UUID childRunId, AgentState state) {
        }

        public void onComplete(SubagentResult result) {
        }
    }
}
