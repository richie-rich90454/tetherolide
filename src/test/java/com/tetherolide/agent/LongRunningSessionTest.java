package com.tetherolide.agent;

import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.failure.FakeAdapterBase;
import com.tetherolide.policy.PermissionDecision;
import com.tetherolide.policy.PermissionEngine;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.policy.PermissionRule;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.tool.ToolResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * A long run checkpoints every iteration, is cancelled, then resumed. The same
 * non-idempotent tool must run exactly once per distinct call and the working
 * set must stay bounded.
 */
public final class LongRunningSessionTest {

    private static final int TOOL_CALLS = 50;
    private static final int CANCEL_AFTER = 25;

    @Test
    public void cancelledRunResumesWithoutRepeatingTools() {
        CountingTool tool = new CountingTool();
        SimpleToolRegistry tools = new SimpleToolRegistry();
        tools.register(tool);

        ArrayList<String> script = script();

        LongScriptAdapter adapter = new LongScriptAdapter(script);
        MemoryStore store = new MemoryStore();
        RecordingListener listener = new RecordingListener();
        AgentRun run = new AgentRun();
        run.setTask("long task");
        run.setState(AgentState.CREATED);
        store.saveRun(run);

        AgentBudget budget = new AgentBudget();
        budget.setMaxIterations(100);
        budget.setMaxToolCalls(200);
        budget.setTimeoutSeconds(60);

        AgentExecutionTask first = new AgentExecutionTask(
            request(run, adapter, tools, budget), store, listener, new CacheMetrics());
        adapter.setTask(first);
        first.run();

        Assertions.assertEquals(AgentState.CANCELLED, run.getState());
        Assertions.assertTrue(store.checkpointSaves >= CANCEL_AFTER,
            "the run did not checkpoint periodically");

        AgentExecutionTask second = new AgentExecutionTask(
            request(run, adapter, tools, budget), store, listener, new CacheMetrics());
        adapter.setTask(second);
        second.run();

        Assertions.assertEquals(AgentState.COMPLETED, run.getState());
        Assertions.assertEquals(0, listener.errors.size());
        for (Integer count : tool.executions.values()) {
            Assertions.assertEquals(1, count.intValue(),
                "a non-idempotent tool ran more than once for the same call");
        }
        Assertions.assertEquals(TOOL_CALLS, tool.executions.size());
        Assertions.assertTrue(store.countEvents(run.getId(), "skipped_duplicate") >= 1);
        Assertions.assertEquals(TOOL_CALLS, store.artifacts.size());
        Assertions.assertEquals(TOOL_CALLS, store.countEvents(run.getId(), "tool_inspected"));
        Assertions.assertTrue(RunAccounting.modelCalls(run.getMetadataJson()) > 0,
            "token usage was not persisted on the run");
        Assertions.assertTrue(RunAccounting.totalTokens(run.getMetadataJson()) > 0);
        Assertions.assertTrue(second.retainedMessageCount() <= 256,
            "the working message set was not bounded");
        // The resumed history and event log stay within the budgeted maximum.
        Assertions.assertTrue(store.loadEvents(run.getId()).size() <= 2000);
    }

    @Test
    public void failureIsRecordedOnTheRun() {
        ArrayList<String> script = new ArrayList<String>();
        script.add("ERROR");
        LongScriptAdapter adapter = new LongScriptAdapter(script);
        MemoryStore store = new MemoryStore();
        RecordingListener listener = new RecordingListener();
        AgentRun run = new AgentRun();
        run.setTask("failing task");
        run.setState(AgentState.CREATED);
        store.saveRun(run);
        SimpleToolRegistry tools = new SimpleToolRegistry();
        tools.register(new CountingTool());

        AgentExecutionTask task = new AgentExecutionTask(
            request(run, adapter, tools, new AgentBudget()), store, listener, new CacheMetrics());
        adapter.setTask(task);
        task.run();

        Assertions.assertEquals(AgentState.FAILED, run.getState());
        Assertions.assertTrue(RunAccounting.errorMessage(run.getMetadataJson()).contains("boom"),
            "the failure was not persisted on the run");
    }

    private static ArrayList<String> script() {
        ArrayList<String> script = new ArrayList<String>();
        for (int index = 0; index < CANCEL_AFTER; index++) {
            script.add("t" + index);
        }
        script.add("CANCEL");
        script.add("t" + (CANCEL_AFTER - 1));
        for (int index = CANCEL_AFTER; index < TOOL_CALLS; index++) {
            script.add("t" + index);
        }
        script.add("ANSWER");
        return script;
    }

    private static AgentRequest request(AgentRun run, LongScriptAdapter adapter,
                                        ToolRegistry tools, AgentBudget budget) {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("long-session-fake");
        AgentRequest request = new AgentRequest();
        request.setTask("long task");
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setAccount(account);
        request.setModelId("long-session-model");
        request.setAdapter(adapter);
        request.setTools(tools);
        request.setPermissions(new AllowAll());
        request.setBudget(budget);
        request.setResumeRun(run);
        return request;
    }

    /** Drives a fixed script; a CANCEL entry cancels the task that is currently running. */
    private static final class LongScriptAdapter extends FakeAdapterBase {

        private final ArrayList<String> script;
        private int position;
        private AgentExecutionTask task;

        LongScriptAdapter(ArrayList<String> scriptValue) {
            this.script = scriptValue;
        }

        void setTask(AgentExecutionTask value) {
            this.task = value;
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            String token = position < script.size() ? script.get(position) : "ANSWER";
            position++;
            if ("CANCEL".equals(token)) {
                if (task != null) {
                    task.cancel();
                }
            } else if ("ERROR".equals(token)) {
                InferenceChunk failure = new InferenceChunk();
                failure.setType(InferenceChunk.ERROR);
                failure.setText("boom");
                listener.onChunk(failure);
            } else if ("ANSWER".equals(token)) {
                InferenceChunk answer = new InferenceChunk();
                answer.setType(InferenceChunk.DELTA);
                answer.setText("all done");
                listener.onChunk(answer);
            } else {
                InferenceChunk call = new InferenceChunk();
                call.setType(InferenceChunk.TOOL_CALL);
                call.setToolCallJson("{\"name\":\"write_file\",\"arguments\":"
                    + "\"{\\\"path\\\":\\\"out/" + token + ".txt\\\",\\\"token\\\":\\\""
                    + token + "\\\"}\"}");
                listener.onChunk(call);
            }
            InferenceChunk usage = new InferenceChunk();
            usage.setType(InferenceChunk.USAGE);
            com.tetherolide.domain.TokenUsage tokens = new com.tetherolide.domain.TokenUsage();
            tokens.setPromptTokens(10);
            tokens.setCompletionTokens(2);
            usage.setUsage(tokens);
            listener.onChunk(usage);
            InferenceChunk done = new InferenceChunk();
            done.setType(InferenceChunk.DONE);
            listener.onChunk(done);
            listener.onComplete();
            return new ImmediateHandle();
        }
    }

    private static final class ImmediateHandle implements InferenceHandle {

        public void cancel() {
        }

        public boolean isCancelled() {
            return false;
        }

        public boolean isDone() {
            return true;
        }
    }

    /** Counts execution per token so a replayed call is visible. */
    private static final class CountingTool implements Tool {

        private final Map<String, Integer> executions = new HashMap<String, Integer>();

        public String name() {
            return "write_file";
        }

        public String description() {
            return "counts invocations";
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\"}";
        }

        public ToolResult execute(String argumentsJson) {
            String token = AgentJson.field(argumentsJson, "token");
            Integer count = executions.get(token);
            executions.put(token, count == null ? 1 : count + 1);
            ToolResult result = ToolResult.success("wrote " + token);
            result.setDataJson("{\"bytes\":" + token.length() + "}");
            return result;
        }
    }

    private static final class AllowAll implements PermissionEngine {

        public PermissionDecision evaluate(PermissionRequest request) {
            return new PermissionDecision(PermissionOutcome.ALLOW, "test allow");
        }

        public void record(PermissionRequest request, PermissionDecision decision) {
        }

        public void addRule(PermissionRule rule) {
        }

        public void clearRules() {
        }
    }

    private static final class RecordingListener implements AgentListener {

        private final ArrayList<String> errors = new ArrayList<String>();

        public void onEvent(AgentEvent event) {
        }

        public void onState(AgentRun run) {
        }

        public void onOutput(String text) {
        }

        public void onComplete(AgentRun run) {
        }

        public void onError(String message) {
            errors.add(message);
        }
    }

    private static final class MemoryStore implements AgentStore {

        private final Map<UUID, AgentRun> runs = new HashMap<UUID, AgentRun>();
        private final Map<UUID, ArrayList<AgentEvent>> events =
            new HashMap<UUID, ArrayList<AgentEvent>>();
        private final Map<UUID, Checkpoint> checkpoints = new HashMap<UUID, Checkpoint>();
        private final ArrayList<Artifact> artifacts = new ArrayList<Artifact>();
        private int checkpointSaves;

        public synchronized void saveRun(AgentRun run) {
            runs.put(run.getId(), run);
        }

        public synchronized AgentRun loadRun(UUID runId) {
            return runs.get(runId);
        }

        public synchronized List<AgentRun> loadResumableRuns() {
            return new ArrayList<AgentRun>(runs.values());
        }

        public synchronized void appendEvent(AgentEvent event) {
            ArrayList<AgentEvent> list = events.get(event.getRunId());
            if (list == null) {
                list = new ArrayList<AgentEvent>();
                events.put(event.getRunId(), list);
            }
            list.add(event);
        }

        public synchronized List<AgentEvent> loadEvents(UUID runId) {
            ArrayList<AgentEvent> list = events.get(runId);
            if (list == null) {
                return new ArrayList<AgentEvent>();
            }
            return new ArrayList<AgentEvent>(list);
        }

        public synchronized void saveCheckpoint(Checkpoint checkpoint) {
            checkpointSaves++;
            checkpoints.put(checkpoint.getRunId(), checkpoint);
        }

        public synchronized Checkpoint loadLatestCheckpoint(UUID runId) {
            return checkpoints.get(runId);
        }

        public synchronized boolean saveArtifact(Artifact artifact) {
            artifacts.add(artifact);
            return true;
        }

        synchronized int countEvents(UUID runId, String type) {
            ArrayList<AgentEvent> list = events.get(runId);
            if (list == null) {
                return 0;
            }
            int count = 0;
            for (int index = 0; index < list.size(); index++) {
                if (type.equals(list.get(index).getEventType())) {
                    count++;
                }
            }
            return count;
        }
    }
}
