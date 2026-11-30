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
import com.tetherolide.tool.ToolRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Regression tests for agent loop recovery after denial and delegation. */
public final class AgentRecoveryDefectTest {

    private static final String ARGUMENTS = "{\"task\":\"find docs\"}";
    private static final String DELEGATE_CALL = "{\"name\":\"delegate_subagent\","
        + "\"arguments\":\"{\\\"task\\\":\\\"find docs\\\"}\"}";
    private static final String ECHO_CALL =
        "{\"name\":\"echo\",\"arguments\":\"{\\\"text\\\":\\\"ok\\\"}\"}";

    @Test
    public void deniedToolCallDoesNotFailTheRun() {
        RecordingStore store = new RecordingStore();
        AgentRun run = pausedRun(store, 1L, "{\"iteration\":1,\"staging\":\"tool\"}");

        execute(store, run, new CallThenAnswer(ECHO_CALL));

        Assertions.assertEquals(AgentState.COMPLETED, run.getState());
        Assertions.assertEquals(0, store.countEvents("failed"));
        Assertions.assertEquals(1, store.countEvents("tool_result"));
    }

    @Test
    public void resumeDoesNotReplayDelegatedToolBatch() throws Exception {
        RecordingStore store = new RecordingStore();
        AgentRun run = pausedRun(store, 1L, "{\"iteration\":1,\"staging\":\"tool\"}");

        execute(store, run, new CallThenAnswer(DELEGATE_CALL));
        Assertions.assertEquals(1, store.countEvents("delegation_denied"));
        String stableKey = stableKey(run.getId());
        Assertions.assertTrue(hasKeyedEvent(store, run.getId(), stableKey),
            "delegation tool result must persist a key that survives resume");

        run.setState(AgentState.PAUSED);
        store.saveRun(run);
        execute(store, run, new CallThenAnswer(DELEGATE_CALL));

        Assertions.assertEquals(1, store.countEvents("delegation_denied"),
            "resume replayed an already executed delegation");
        Assertions.assertEquals(1, store.countEvents("skipped_duplicate"));
    }

    @Test
    public void toolFailureErrorIsSanitizedBeforeItReachesEvents() {
        RecordingStore store = new RecordingStore();
        AgentRun run = pausedRun(store, 1L, "{\"iteration\":1,\"staging\":\"tool\"}");
        AgentRequest request = requestFor(run, new CallThenAnswer(ECHO_CALL), new LeakyTools(),
            new AllowAll());

        new AgentExecutionTask(request, store, new SilentListener(), new CacheMetrics()).run();

        String payload = eventPayload(store, run.getId(), "tool_result");
        Assertions.assertFalse(payload.contains("sk-leaked"),
            "a tool failure must not leak a credential into the event log");
    }

    @Test
    public void toolExceptionDoesNotEscapeOrLeaveRunStuck() {
        RecordingStore store = new RecordingStore();
        AgentRun run = pausedRun(store, 1L, "{\"iteration\":1,\"staging\":\"tool\"}");
        AgentRequest request = requestFor(run, new CallThenAnswer(ECHO_CALL),
            new FailingTools(), new AllowAll());

        new AgentExecutionTask(request, store, new SilentListener(), new CacheMetrics()).run();

        Assertions.assertEquals(AgentState.COMPLETED, run.getState());
        Assertions.assertEquals(1, store.countEvents("tool_result"));
        String payload = eventPayload(store, run.getId(), "tool_result");
        Assertions.assertFalse(payload.contains("sk-leaked"),
            "a tool exception must not leak a credential into the event log");
    }

    private static String eventPayload(RecordingStore store, UUID runId, String type) {
        List<AgentEvent> events = store.loadEvents(runId);
        for (int index = 0; index < events.size(); index++) {
            if (type.equals(events.get(index).getEventType())) {
                return events.get(index).getPayloadJson();
            }
        }
        return "";
    }

    private static AgentRun pausedRun(RecordingStore store, long sequence, String stateJson) {
        AgentRun run = new AgentRun();
        run.setState(AgentState.PAUSED);
        run.setTask("recovery defect task");
        store.saveRun(run);
        Checkpoint checkpoint = new Checkpoint();
        checkpoint.setRunId(run.getId());
        checkpoint.setSequence(sequence);
        checkpoint.setStateJson(stateJson);
        store.saveCheckpoint(checkpoint);
        return run;
    }

    private static void execute(RecordingStore store, AgentRun run, CallThenAnswer adapter) {
        new AgentExecutionTask(requestFor(run, adapter, new EmptyTools(), new DenyAll()),
            store, new SilentListener(), new CacheMetrics()).run();
    }

    private static AgentRequest requestFor(AgentRun run, CallThenAnswer adapter,
                                           ToolRegistry tools, PermissionEngine permissions) {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("recovery-defect-fake");
        AgentRequest request = new AgentRequest();
        request.setTask(run.getTask());
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setAccount(account);
        request.setModelId("recovery-defect-model");
        request.setAdapter(adapter);
        request.setResumeRun(run);
        request.setTools(tools);
        request.setPermissions(permissions);
        AgentBudget budget = new AgentBudget();
        budget.setTimeoutSeconds(5);
        budget.setMaxIterations(4);
        request.setBudget(budget);
        return request;
    }

    private static boolean hasKeyedEvent(RecordingStore store, UUID runId, String key) {
        List<AgentEvent> events = store.loadEvents(runId);
        String needle = "\"key\":\"" + key + "\"";
        for (int index = 0; index < events.size(); index++) {
            if ("tool_result".equals(events.get(index).getEventType())
                    && events.get(index).getPayloadJson().contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static String stableKey(UUID runId) throws Exception {
        String value = runId.toString() + ":delegate_subagent:" + ARGUMENTS;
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
    }

    private static final class CallThenAnswer extends FakeAdapterBase {

        private final String call;
        private int executions;

        CallThenAnswer(String callValue) {
            this.call = callValue;
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            this.executions++;
            if (this.executions == 1) {
                InferenceChunk tool = new InferenceChunk();
                tool.setType(InferenceChunk.TOOL_CALL);
                tool.setToolCallJson(this.call);
                listener.onChunk(tool);
            }
            InferenceChunk answer = new InferenceChunk();
            answer.setType(InferenceChunk.DELTA);
            answer.setText("done");
            listener.onChunk(answer);
            InferenceChunk finished = new InferenceChunk();
            finished.setType(InferenceChunk.DONE);
            finished.setFinishReason("stop");
            listener.onChunk(finished);
            listener.onComplete();
            return new CompletedHandle();
        }
    }

    private static final class CompletedHandle implements InferenceHandle {
        public void cancel() {
        }

        public boolean isCancelled() {
            return false;
        }

        public boolean isDone() {
            return true;
        }
    }

    private static final class EmptyTools implements ToolRegistry {
        public void register(com.tetherolide.tool.Tool value) {
        }

        public com.tetherolide.tool.Tool find(String name) {
            return null;
        }

        public List<com.tetherolide.tool.Tool> all() {
            return new ArrayList<com.tetherolide.tool.Tool>();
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

    private static final class FailingTools implements ToolRegistry {
        public void register(com.tetherolide.tool.Tool value) {
        }

        public com.tetherolide.tool.Tool find(String name) {
            return new com.tetherolide.tool.Tool() {
                public String name() {
                    return name;
                }

                public String description() {
                    return "throws";
                }

                public String inputSchemaJson() {
                    return "{\"type\":\"object\"}";
                }

                public com.tetherolide.tool.ToolResult execute(String argumentsJson) {
                    throw new IllegalStateException("tool exploded: Authorization: Bearer sk-leaked");
                }
            };
        }

        public List<com.tetherolide.tool.Tool> all() {
            return new ArrayList<com.tetherolide.tool.Tool>();
        }
    }

    private static final class LeakyTools implements ToolRegistry {
        public void register(com.tetherolide.tool.Tool value) {
        }

        public com.tetherolide.tool.Tool find(String name) {
            return new StubTool() {
                public com.tetherolide.tool.ToolResult execute(String argumentsJson) {
                    return com.tetherolide.tool.ToolResult.failure(
                        "Authorization: Bearer sk-leaked rejected");
                }
            };
        }

        public List<com.tetherolide.tool.Tool> all() {
            return new ArrayList<com.tetherolide.tool.Tool>();
        }
    }

    private static abstract class StubTool implements com.tetherolide.tool.Tool {
        public String name() {
            return "echo";
        }

        public String description() {
            return "stub";
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\"}";
        }
    }

    private static final class DenyAll implements PermissionEngine {
        public PermissionDecision evaluate(PermissionRequest request) {
            return new PermissionDecision(PermissionOutcome.DENY, "test deny");
        }

        public void record(PermissionRequest request, PermissionDecision decision) {
        }

        public void addRule(PermissionRule rule) {
        }

        public void clearRules() {
        }
    }

    private static final class SilentListener implements AgentListener {
        public void onEvent(AgentEvent event) {
        }

        public void onState(AgentRun run) {
        }

        public void onOutput(String text) {
        }

        public void onComplete(AgentRun run) {
        }

        public void onError(String message) {
        }
    }

    private static final class RecordingStore implements AgentStore {

        private final Map<UUID, AgentRun> runs = new LinkedHashMap<UUID, AgentRun>();
        private final Map<UUID, ArrayList<AgentEvent>> events =
            new LinkedHashMap<UUID, ArrayList<AgentEvent>>();
        private final Map<UUID, Checkpoint> checkpoints =
            new LinkedHashMap<UUID, Checkpoint>();

        public void saveRun(AgentRun run) {
            this.runs.put(run.getId(), run);
        }

        public AgentRun loadRun(UUID runId) {
            return this.runs.get(runId);
        }

        public List<AgentRun> loadResumableRuns() {
            return new ArrayList<AgentRun>(this.runs.values());
        }

        public void appendEvent(AgentEvent event) {
            ArrayList<AgentEvent> list = this.events.get(event.getRunId());
            if (list == null) {
                list = new ArrayList<AgentEvent>();
                this.events.put(event.getRunId(), list);
            }
            list.add(event);
        }

        public List<AgentEvent> loadEvents(UUID runId) {
            ArrayList<AgentEvent> list = this.events.get(runId);
            if (list == null) {
                return new ArrayList<AgentEvent>();
            }
            return new ArrayList<AgentEvent>(list);
        }

        public void saveCheckpoint(Checkpoint checkpoint) {
            this.checkpoints.put(checkpoint.getRunId(), checkpoint);
        }

        public Checkpoint loadLatestCheckpoint(UUID runId) {
            return this.checkpoints.get(runId);
        }

        int countEvents(String type) {
            int count = 0;
            for (ArrayList<AgentEvent> list : this.events.values()) {
                for (int index = 0; index < list.size(); index++) {
                    if (type.equals(list.get(index).getEventType())) {
                        count++;
                    }
                }
            }
            return count;
        }
    }
}
