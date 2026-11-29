package com.tetherolide.agent;

import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.context.ContextBuilder;
import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.Ids;
import com.tetherolide.domain.TokenUsage;
import com.tetherolide.domain.ChatMessage;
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
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded native agent loop: plan, infer, authorize, execute, checkpoint, repeat. */
public class AgentExecutionTask implements Runnable {

    private final AgentRequest request;
    private final AgentStore store;
    private final AgentListener listener;
    private final CacheMetrics metrics;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile InferenceHandle handle;
    private volatile AgentRun run;
    private long eventSequence;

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

        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        ChatMessage first = new ChatMessage();
        first.setRole("user");
        first.setText(request.getTask() == null ? "" : request.getTask());
        messages.add(first);

        Set<String> executedKeys = loadExecutedKeys();
        int iteration = 0;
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

        while (iteration < budget.getMaxIterations()) {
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
            if (!moveTo(AgentState.WAITING_FOR_MODEL)) {
                return;
            }
            String toolsJson = toolSchemas();
            ContextBuilder builder = new ContextBuilder();
            ContextSnapshot context = builder.build(agentInstructions(),
                "Workspace: " + safe(request.getWorkspace()), toolsJson, messages,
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

            List<ToolInvocation> calls = AgentJson.extractCalls(collector.getToolText());
            if (calls.isEmpty()) {
                if (!moveTo(AgentState.COMPLETED)) {
                    return;
                }
                saveCheckpoint(iteration, "");
                emitEvent("completed", "{\"answer\":" + quote(answer) + "}");
                listener.onComplete(run);
                return;
            }
            for (int index = 0; index < calls.size(); index++) {
                ToolInvocation call = calls.get(index);
                toolCalls++;
                if (toolCalls > budget.getMaxToolCalls()) {
                    fail("Tool-call budget exhausted");
                    return;
                }
                String key = key(run.getId().toString() + ":" + iteration + ":"
                    + call.getName() + ":" + call.getArguments());
                if (executedKeys.contains(key)) {
                    emitEvent("skipped_duplicate", "{\"key\":\"" + key + "\"}");
                    continue;
                }
                executedKeys.add(key);
                String result = authorizeAndExecute(call, request.getWorkspace());
                ChatMessage toolMessage = new ChatMessage();
                toolMessage.setRole("tool");
                toolMessage.setText(call.getName() + ": " + result);
                messages.add(toolMessage);
                emitEvent("tool_result", "{\"key\":\"" + key + "\",\"tool\":"
                    + quote(call.getName()) + ",\"result\":" + quote(result) + "}");
            }
            saveCheckpoint(iteration, "tool");
            emitEvent("checkpoint", "{\"iteration\":" + iteration + "}");
        }
        fail("Iteration budget exhausted");
    }

    private String authorizeAndExecute(ToolInvocation call, String workspace) {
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
        if (!moveTo(AgentState.EXECUTING)) {
            return "invalid state transition";
        }
        Tool tool = request.getTools() == null ? null : request.getTools().find(call.getName());
        if (tool == null) {
            return "unknown tool: " + call.getName();
        }
        ToolResult result = tool.execute(call.getArguments());
        if (!result.isOk()) {
            return "error: " + result.getError();
        }
        String output = result.getOutput();
        if (output.length() > 32768) {
            output = output.substring(0, 32768) + "\n[output truncated]";
        }
        return output;
    }

    private String operationName(String tool) {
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
        if (request.getTools() != null) {
            List<Tool> tools = request.getTools().all();
            for (int index = 0; index < tools.size(); index++) {
                if (index > 0) {
                    builder.append(',');
                }
                Tool tool = tools.get(index);
                builder.append("{\"name\":").append(quote(tool.name()))
                    .append(",\"description\":").append(quote(tool.description()))
                    .append(",\"parameters\":{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"},\"command\":{\"type\":\"string\"},\"arguments\":{\"type\":\"string\"}}}}");
            }
        }
        return builder.append(']').toString();
    }

    private String agentInstructions() {
        return "You are Tetherolide's native agent. Work in the stated workspace. "
            + "State a short plan, then use the available tools to make real changes. "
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
        String value = AgentJson.field(checkpoint.getStateJson(), "iteration");
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException error) {
            return 0;
        }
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
}
