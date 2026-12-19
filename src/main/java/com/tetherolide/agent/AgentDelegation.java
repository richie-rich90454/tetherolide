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

/** Delegated subagent work for one agent owner.run. */
final class AgentDelegation {

    private final AgentExecutionTask owner;

    AgentDelegation(AgentExecutionTask ownerValue) {
        this.owner = ownerValue;
    }

    boolean handleDelegations(ArrayList<ToolInvocation> delegations,
            ArrayList<String> delegationKeys, ArrayList<ChatMessage> messages,
            int executedIterations, int toolCalls, long deadline, int iteration) {
        if (delegations.size() == 0) {
            return true;
        }
        // Children may only spend what this owner.run still has left.
        AgentBudget remaining = remainingBudget(owner.budget, executedIterations, toolCalls, deadline);
        SubagentResult aggregate = delegateBatch(delegations, remaining);
        String result = formatAggregate(aggregate);
        for (int index = 0; index < delegationKeys.size(); index++) {
            owner.addToolMessage(messages, AgentExecutionTask.DELEGATE_TOOL, result, delegationKeys.get(index));
        }
        if (aggregate.getState() == AgentState.FAILED) {
            owner.saveCheckpoint(iteration, "delegated", owner.lastDelegationSummary);
            owner.fail("Delegation failed: " + AgentExecutionTask.safe(aggregate.getError()));
            return false;
        }
        if (aggregate.getState() == AgentState.CANCELLED) {
            // The batch may have owner.run; its keys and summary are persisted first so a
            // resume never repeats delegated work.
            owner.saveCheckpoint(iteration, "delegated", owner.lastDelegationSummary);
            if (owner.moveTo(AgentState.CANCELLED)) {
                owner.listener.onComplete(owner.run);
            }
            return false;
        }
        return true;
    }

    ToolOutcome authorizeAndExecute(ToolInvocation call, String workspace) {
        String denial = authorize(call, workspace);
        if (denial != null) {
            return new ToolOutcome(denial, false);
        }
        Tool tool = owner.request.getTools() == null ? null : owner.request.getTools().find(call.getName());
        if (tool == null) {
            return new ToolOutcome("unknown tool: " + call.getName(), false);
        }
        ToolResult result;
        try {
            result = tool.execute(call.getArguments());
        } catch (RuntimeException error) {
            return new ToolOutcome("error: " + ErrorText.safe(error.getMessage(), "tool failed"),
                false);
        }
        // The verdict, not just the text, decides the next step.
        ToolInspection inspection = ToolInspection.inspect(result);
        owner.emitEvent("tool_inspected", "{\"tool\":" + AgentExecutionTask.quote(call.getName())
            + ",\"inspection\":" + inspection.toJson() + "}");
        if (!inspection.isOk()) {
            return new ToolOutcome("error: " + inspection.failureText(), false);
        }
        recordArtifact(call, result);
        String output = result.getOutput();
        if (output.length() > AgentExecutionTask.MAX_RESULT_LENGTH) {
            output = output.substring(0, AgentExecutionTask.MAX_RESULT_LENGTH) + "\n[output truncated]";
        }
        return new ToolOutcome(output, true);
    }

    /** Persists a bounded artifact for a file output; skipped when the owner.store has none. */
    private void recordArtifact(ToolInvocation call, ToolResult result) {
        if (!AgentExecutionTask.isFileOutput(call.getName())) {
            return;
        }
        String path = AgentJson.field(call.getArguments(), "path");
        if (path.length() == 0) {
            path = AgentJson.field(call.getArguments(), "file_path");
        }
        if (path.length() == 0) {
            return;
        }
        AgentStore.Artifact artifact = new AgentStore.Artifact();
        artifact.setRunId(owner.run.getId());
        artifact.setArtifactType(AgentExecutionTask.bounded(call.getName(), 64));
        artifact.setName(AgentExecutionTask.bounded(path, 512));
        artifact.setStorageKey(AgentExecutionTask.bounded(path, 1024));
        artifact.setMediaType(AgentExecutionTask.mediaType(path));
        int bytes = AgentJson.number(result.getDataJson(), "bytes");
        artifact.setSizeBytes(bytes < 0 ? result.getOutput().length() : bytes);
        artifact.setSha256(AgentExecutionTask.digest(result.getOutput()));
        artifact.setMetadataJson(AgentExecutionTask.bounded(result.getDataJson(), 4096));
        if (owner.store.saveArtifact(artifact)) {
            owner.emitEvent("artifact_recorded", "{\"type\":" + AgentExecutionTask.quote(artifact.getArtifactType())
                + ",\"name\":" + AgentExecutionTask.quote(artifact.getName())
                + ",\"bytes\":" + artifact.getSizeBytes() + "}");
        }
    }

    // Returns null when allowed, otherwise the denial text to report to the model.
    private String authorize(ToolInvocation call, String workspace) {
        PermissionRequest permission = new PermissionRequest();
        permission.setWorkspace(workspace == null ? "" : workspace);
        permission.setAgentId(Ids.text(owner.run.getId()));
        permission.setTool(call.getName());
        permission.setOperation(ToolOperation.forCall(call.getName(), call.getArguments()));
        String path = AgentJson.field(call.getArguments(), "path");
        if (path.length() == 0) {
            path = AgentJson.field(call.getArguments(), "file_path");
        }
        permission.setPath(path);
        permission.setCommand(AgentJson.field(call.getArguments(), "command"));
        permission.setOutsideWorkspace(owner.isOutside(workspace, path));
        permission.setDestructive("delete_file".equals(call.getName())
            || "move_file".equals(call.getName()));
        PermissionOutcome outcome = PermissionOutcome.DENY;
        PermissionEngine engine = owner.request.getPermissions();
        if (engine != null) {
            PermissionDecision decision = engine.evaluate(permission);
            outcome = decision.getOutcome();
            engine.record(permission, decision);
            owner.emitEvent("permission", "{\"tool\":" + AgentExecutionTask.quote(call.getName())
                + ",\"outcome\":\"" + outcome.name() + "\",\"reason\":"
                + AgentExecutionTask.quote(decision.getReason()) + "}");
        }
        boolean allowed = outcome == PermissionOutcome.ALLOW
            || outcome == PermissionOutcome.ALLOW_ONCE
            || outcome == PermissionOutcome.ALLOW_WITHIN_SCOPE;
        if (outcome == PermissionOutcome.ASK) {
            owner.moveTo(AgentState.WAITING_FOR_APPROVAL);
            allowed = owner.request.getApprovals() != null && owner.request.getApprovals().approve(permission);
        }
        if (!allowed) {
            return "denied by permission policy (" + outcome.name() + ")";
        }
        if (!ensureExecuting()) {
            return "invalid state transition";
        }
        return null; // why: null means the call is authorized
    }

    private boolean ensureExecuting() {
        if (owner.run.getState() == AgentState.EXECUTING) {
            return true;
        }
        return owner.moveTo(AgentState.EXECUTING);
    }

    private SubagentResult delegateBatch(ArrayList<ToolInvocation> delegations,
                                         AgentBudget parentBudget) {
        owner.lastDelegationSummary = null;
        String denial = authorize(delegations.get(0), owner.request.getWorkspace());
        if (denial != null) {
            owner.emitEvent("delegation_denied", "{\"reason\":" + AgentExecutionTask.quote(denial) + "}");
            return messageResult(denial);
        }
        if (!AgentExecutionTask.SUBAGENT_CAPACITY.tryAcquire()) {
            owner.emitEvent("delegation_denied", "{\"reason\":\"global subagent capacity exhausted\"}");
            return messageResult("global subagent capacity exhausted");
        }
        SubagentManager manager = null;
        try {
            manager = new SubagentManager(owner.store, owner.metrics, parentBudget);
            owner.subagentManager = manager;
            int depth = currentDepth() + 1;
            for (int index = 0; index < delegations.size(); index++) {
                ToolInvocation call = delegations.get(index);
                SubagentRequest child = buildSubagentRequest(call, depth, parentBudget);
                String task = child.getTask() == null ? "" : child.getTask();
                if (task.length() == 0) {
                    owner.emitEvent("delegation_rejected", "{\"reason\":\"a task is required\"}");
                    continue;
                }
                UUID childId = manager.submit(child, AgentExecutionTask.IGNORED_LISTENER);
                if (childId != null) {
                    String submittedKey = AgentExecutionTask.key(owner.run.getId().toString() + ":" + call.getName()
                        + ":" + call.getArguments());
                    owner.emitEvent("delegation_submitted", "{\"parent\":"
                        + AgentExecutionTask.quote(Ids.text(owner.run.getId())) + ",\"child\":"
                        + AgentExecutionTask.quote(Ids.text(childId)) + ",\"depth\":" + depth
                        + ",\"key\":" + AgentExecutionTask.quote(submittedKey)
                        + ",\"task\":" + AgentExecutionTask.quote(task) + "}");
                }
            }
            if (!manager.waitForIdle(parentBudget.getTimeoutSeconds())) {
                manager.cancelAll();
                return messageResult("subagent batch timed out");
            }
            SubagentResult aggregate = manager.aggregate(owner.run.getId(), owner.request.getTask());
            DelegationSummary summary = buildDelegationSummary(aggregate, manager);
            owner.lastDelegationSummary = summary;
            owner.emitEvent("delegation_aggregated", "{\"parent\":"
                + AgentExecutionTask.quote(Ids.text(owner.run.getId())) + ",\"state\":"
                + AgentExecutionTask.quote(aggregate.getState() == null ? "UNKNOWN" : aggregate.getState().name())
                + ",\"children\":" + delegations.size()
                + ",\"hash\":" + AgentExecutionTask.quote(summary.getAggregateHash()) + "}");
            return aggregate;
        } finally {
            owner.subagentManager = null;
            if (manager != null) {
                manager.shutdown();
            }
            AgentExecutionTask.SUBAGENT_CAPACITY.release();
        }
    }

    private SubagentRequest buildSubagentRequest(ToolInvocation call, int depth,
                                                 AgentBudget parentBudget) {
        SubagentRequest child = new SubagentRequest();
        child.setParentRunId(owner.run.getId());
        child.setWorkspace(owner.request.getWorkspace());
        child.setAccount(owner.request.getAccount());
        String modelId = AgentJson.field(call.getArguments(), "model_id");
        child.setModelId(modelId.length() > 0 ? modelId : owner.request.getModelId());
        child.setAdapter(owner.request.getAdapter());
        child.setTools(owner.request.getTools());
        child.setPermissions(owner.request.getPermissions());
        child.setApprovals(owner.request.getApprovals());
        child.setBudget(parseBudget(call.getArguments(), parentBudget));
        child.setDepth(depth);
        child.setTask(AgentJson.field(call.getArguments(), "task"));
        return child;
    }

    private AgentBudget parseBudget(String arguments, AgentBudget parentBudget) {
        AgentBudget result = new AgentBudget();
        result.setMaxIterations(Math.min(intField(arguments, "max_iterations",
            parentBudget.getMaxIterations()), parentBudget.getMaxIterations()));
        result.setTimeoutSeconds(Math.min(intField(arguments, "timeout_seconds",
            parentBudget.getTimeoutSeconds()), parentBudget.getTimeoutSeconds()));
        result.setMaxOutputTokens(Math.min(intField(arguments, "max_output_tokens",
            parentBudget.getMaxOutputTokens()), parentBudget.getMaxOutputTokens()));
        result.setMaxToolCalls(Math.min(intField(arguments, "max_tool_calls",
            parentBudget.getMaxToolCalls()), parentBudget.getMaxToolCalls()));
        return result;
    }

    /** The owner.budget left after the iterations and tool calls already spent. */
    private AgentBudget remainingBudget(AgentBudget total, int iterationsUsed, int toolCallsUsed,
                                        long deadline) {
        AgentBudget remaining = new AgentBudget();
        remaining.setMaxIterations(total.getMaxIterations() - iterationsUsed);
        long secondsLeft = (deadline - System.currentTimeMillis()) / 1000L;
        remaining.setTimeoutSeconds((int) Math.max(0L, secondsLeft));
        remaining.setMaxOutputTokens(total.getMaxOutputTokens());
        remaining.setMaxToolCalls(total.getMaxToolCalls() - toolCallsUsed);
        return remaining;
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
        String value = AgentJson.field(owner.run.getMetadataJson(), "depth");
        if (value.length() == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    /** One bounded summary per delegated batch; children keep their final states. */
    private DelegationSummary buildDelegationSummary(SubagentResult aggregate,
                                                      SubagentManager manager) {
        DelegationSummary summary = new DelegationSummary();
        summary.setParentRunId(owner.run.getId());
        summary.setAggregateState(aggregate == null ? null : aggregate.getState());
        String output = aggregate == null || aggregate.getOutput() == null
            ? "" : aggregate.getOutput();
        summary.setAggregateHash(AgentExecutionTask.key(output));
        if (manager != null) {
            List<SubagentResult> results = manager.results();
            for (int index = 0; index < results.size(); index++) {
                SubagentResult child = results.get(index);
                summary.addChild(child.getChildRunId(), child.getState());
            }
        }
        return summary;
    }

    /** Rebuilds a short delegation answer from the checkpoint instead of the children. */
    String recoveredText() {
        String state = owner.recoveredDelegation.getAggregateState() == null
            ? "UNKNOWN" : owner.recoveredDelegation.getAggregateState().name();
        return "state=" + state + " children=" + owner.recoveredDelegation.childCount()
            + " hash=" + owner.recoveredDelegation.getAggregateHash()
            + " (recovered from checkpoint; children were not replayed)";
    }

    private SubagentResult messageResult(String message) {
        SubagentResult result = new SubagentResult();
        result.setChildRunId(owner.run.getId());
        result.setTask(owner.request.getTask());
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
        text.append('\n').append(AgentExecutionTask.safe(aggregate.getOutput()));
        if (text.length() > 32768) {
            return text.substring(0, 32768) + "\n[output truncated]";
        }
        return text.toString();
    }
}
