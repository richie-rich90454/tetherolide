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
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.tool.ToolResult;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Startup recovery cancels uncertain work and pauses clean work for manual resume. */
public class AgentCoordinatorRecoveryTest {

    private static final String TOOL_ARGUMENTS = "{\"text\":\"ok\"}";
    private static final String ECHO_CALL =
        "{\"name\":\"echo\",\"arguments\":\"{\\\"text\\\":\\\"ok\\\"}\"}";
    private static final String MARKER_CALL = "{\"name\":\"marker\",\"arguments\":\"{}\"}";

    @Test
    public void interruptedRunIsCancelledAndSkipEventIsWritten() {
        RecordingStore store = new RecordingStore();
        AgentRun run = store.addRun(AgentState.EXECUTING);
        store.addCheckpoint(run.getId(), 4L, "{\"iteration\":4,\"staging\":\"tool\"}");
        RecordingHandler handler = new RecordingHandler();
        AgentCoordinator coordinator = new AgentCoordinator(store, new CacheMetrics());
        try {
            coordinator.recoverInterruptedRuns(handler);
            Assertions.assertEquals(AgentState.CANCELLED, store.loadRun(run.getId()).getState());
            Assertions.assertEquals(0, handler.recovered.size());
            Assertions.assertEquals(1, handler.skipped.size());
            Assertions.assertEquals(run.getId(), handler.skipped.get(0).getId());
            Assertions.assertTrue(handler.reasons.get(0).contains("checkpoint 4"));
            Assertions.assertEquals(1, store.countEvents("recovery_skipped"));
            Assertions.assertEquals(0, store.countEvents("recovery_notice"));
            String payload = store.eventPayload("recovery_skipped");
            Assertions.assertTrue(payload.contains(run.getId().toString()));
            Assertions.assertTrue(payload.contains("\"checkpoint\":4"));
            Assertions.assertTrue(payload.contains("reason"));
        } finally {
            coordinator.shutdown();
        }
    }

    @Test
    public void cleanAndMissingCheckpointRunsArePausedAndReported() {
        RecordingStore store = new RecordingStore();
        AgentRun clean = store.addRun(AgentState.WAITING_FOR_MODEL);
        Checkpoint checkpoint = store.addCheckpoint(clean.getId(), 3L,
            "{\"iteration\":3,\"staging\":\"\"}");
        AgentRun noCheckpoint = store.addRun(AgentState.PLANNING);
        RecordingHandler handler = new RecordingHandler();
        AgentCoordinator coordinator = new AgentCoordinator(store, new CacheMetrics());
        try {
            coordinator.recoverInterruptedRuns(handler);
            Assertions.assertEquals(AgentState.PAUSED, store.loadRun(clean.getId()).getState());
            Assertions.assertEquals(AgentState.PAUSED,
                store.loadRun(noCheckpoint.getId()).getState());
            Assertions.assertEquals(2, handler.recovered.size());
            Assertions.assertEquals(clean.getId(), handler.recovered.get(0).getId());
            Assertions.assertEquals(checkpoint.getId(), handler.checkpoints.get(0).getId());
            Assertions.assertEquals(noCheckpoint.getId(), handler.recovered.get(1).getId());
            Assertions.assertNull(handler.checkpoints.get(1));
            Assertions.assertEquals(0, handler.skipped.size());
            Assertions.assertEquals(2, store.countEvents("recovery_notice"));
            Assertions.assertEquals(0, store.countEvents("recovery_skipped"));
            Assertions.assertTrue(store.eventPayload("recovery_notice")
                .contains("\"checkpoint\":3"));
        } finally {
            coordinator.shutdown();
        }
    }

    @Test
    public void terminalAndNotStartedRunsAreUntouched() {
        RecordingStore store = new RecordingStore();
        AgentRun completed = store.addRun(AgentState.COMPLETED);
        AgentRun failed = store.addRun(AgentState.FAILED);
        AgentRun created = store.addRun(AgentState.CREATED);
        RecordingHandler handler = new RecordingHandler();
        AgentCoordinator coordinator = new AgentCoordinator(store, new CacheMetrics());
        try {
            coordinator.recoverInterruptedRuns(handler);
            Assertions.assertEquals(AgentState.COMPLETED,
                store.loadRun(completed.getId()).getState());
            Assertions.assertEquals(AgentState.FAILED, store.loadRun(failed.getId()).getState());
            Assertions.assertEquals(AgentState.CREATED, store.loadRun(created.getId()).getState());
            Assertions.assertEquals(0, handler.recovered.size());
            Assertions.assertEquals(0, handler.skipped.size());
            Assertions.assertEquals(0, store.totalEvents());
        } finally {
            coordinator.shutdown();
        }
    }

    @Test
    public void resumeAfterRecoveryDoesNotRepeatToolExecution() throws Exception {
        RecordingStore store = new RecordingStore();
        AgentRun run = store.addRun(AgentState.EXECUTING);
        store.addCheckpoint(run.getId(), 2L, "{\"iteration\":2,\"staging\":\"\"}");
        // The recorded key simulates an echo call that already completed at iteration two.
        store.addEvent(run.getId(), "tool_result",
            "{\"key\":\"" + toolKey(run.getId(), 2) + "\"}");
        RecordingHandler handler = new RecordingHandler();
        CountingTool echo = new CountingTool("echo");
        CountingTool marker = new CountingTool("marker");
        AgentCoordinator coordinator = new AgentCoordinator(store, new CacheMetrics());
        try {
            coordinator.recoverInterruptedRuns(handler);
            Assertions.assertEquals(AgentState.PAUSED, store.loadRun(run.getId()).getState());
            CountDownLatch done = new CountDownLatch(1);
            RecordingListener listener = new RecordingListener(done);
            coordinator.resume(run.getId(), newRequest(echo, marker), listener);
            Assertions.assertTrue(done.await(10L, TimeUnit.SECONDS));
            Assertions.assertNull(listener.error);
            Assertions.assertEquals(AgentState.COMPLETED, listener.finalState);
            Assertions.assertEquals(1, echo.calls.get());
            Assertions.assertEquals(1, marker.calls.get());
            Assertions.assertEquals(1, store.countEvents("skipped_duplicate"));
        } finally {
            coordinator.shutdown();
        }
    }

    private static String toolKey(UUID runId, int iteration) throws Exception {
        String value = runId.toString() + ":" + iteration + ":echo:" + TOOL_ARGUMENTS;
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

    private static AgentRequest newRequest(CountingTool echo, CountingTool marker) {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("recovery-fake");
        AgentRequest request = new AgentRequest();
        request.setTask("recovery resume task");
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setAccount(account);
        request.setModelId("recovery-model");
        request.setAdapter(new EchoThenAnswer());
        TwoToolRegistry tools = new TwoToolRegistry();
        tools.register(echo);
        tools.register(marker);
        request.setTools(tools);
        request.setPermissions(new AllowAll());
        request.setApprovals(new AutoApprove());
        AgentBudget budget = new AgentBudget();
        budget.setTimeoutSeconds(5);
        budget.setMaxIterations(3);
        request.setBudget(budget);
        return request;
    }

    private static class RecordingStore implements AgentStore {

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

        AgentRun addRun(AgentState state) {
            AgentRun run = new AgentRun();
            run.setState(state);
            run.setTask("recovery test");
            this.runs.put(run.getId(), run);
            return run;
        }

        Checkpoint addCheckpoint(UUID runId, long sequence, String stateJson) {
            Checkpoint checkpoint = new Checkpoint();
            checkpoint.setRunId(runId);
            checkpoint.setSequence(sequence);
            checkpoint.setStateJson(stateJson);
            checkpoint.setIdempotencyKey("key-" + sequence);
            this.checkpoints.put(runId, checkpoint);
            return checkpoint;
        }

        void addEvent(UUID runId, String type, String payload) {
            AgentEvent event = new AgentEvent();
            event.setRunId(runId);
            event.setEventType(type);
            event.setPayloadJson(payload);
            appendEvent(event);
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

        int totalEvents() {
            int count = 0;
            for (ArrayList<AgentEvent> list : this.events.values()) {
                count += list.size();
            }
            return count;
        }

        String eventPayload(String type) {
            for (ArrayList<AgentEvent> list : this.events.values()) {
                for (int index = 0; index < list.size(); index++) {
                    AgentEvent event = list.get(index);
                    if (type.equals(event.getEventType())) {
                        return event.getPayloadJson();
                    }
                }
            }
            return "";
        }
    }

    private static class RecordingHandler implements AgentCoordinator.RecoveryHandler {

        private final List<AgentRun> recovered = new ArrayList<AgentRun>();
        private final List<Checkpoint> checkpoints = new ArrayList<Checkpoint>();
        private final List<AgentRun> skipped = new ArrayList<AgentRun>();
        private final List<String> reasons = new ArrayList<String>();

        public void onRecovered(AgentRun run, Checkpoint checkpoint) {
            this.recovered.add(run);
            this.checkpoints.add(checkpoint);
        }

        public void onSkipped(AgentRun run, String reason) {
            this.skipped.add(run);
            this.reasons.add(reason);
        }
    }

    private static class EchoThenAnswer extends FakeAdapterBase {

        private int executions;

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            this.executions++;
            if (this.executions == 3) {
                InferenceChunk answer = new InferenceChunk();
                answer.setType(InferenceChunk.DELTA);
                answer.setText("done");
                listener.onChunk(answer);
            } else {
                InferenceChunk call = new InferenceChunk();
                call.setType(InferenceChunk.TOOL_CALL);
                call.setToolCallJson(ECHO_CALL);
                listener.onChunk(call);
                if (this.executions == 2) {
                    InferenceChunk marker = new InferenceChunk();
                    marker.setType(InferenceChunk.TOOL_CALL);
                    marker.setToolCallJson(MARKER_CALL);
                    listener.onChunk(marker);
                }
            }
            InferenceChunk finished = new InferenceChunk();
            finished.setType(InferenceChunk.DONE);
            finished.setFinishReason("stop");
            listener.onChunk(finished);
            listener.onComplete();
            return new CompletedHandle();
        }
    }

    private static class CompletedHandle implements InferenceHandle {

        public void cancel() {
        }

        public boolean isCancelled() {
            return false;
        }

        public boolean isDone() {
            return true;
        }
    }

    private static class CountingTool implements Tool {

        private final String toolName;
        private final AtomicInteger calls = new AtomicInteger();

        CountingTool(String name) {
            this.toolName = name;
        }

        public String name() {
            return this.toolName;
        }

        public String description() {
            return "counts repeated executions in recovery tests";
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\"}";
        }

        public ToolResult execute(String argumentsJson) {
            this.calls.incrementAndGet();
            return ToolResult.success("echo-ok");
        }
    }

    private static class TwoToolRegistry implements ToolRegistry {

        private final ArrayList<Tool> tools = new ArrayList<Tool>();

        public void register(Tool value) {
            this.tools.add(value);
        }

        public Tool find(String name) {
            for (int index = 0; index < this.tools.size(); index++) {
                Tool tool = this.tools.get(index);
                if (tool.name().equals(name)) {
                    return tool;
                }
            }
            return null;
        }

        public List<Tool> all() {
            return new ArrayList<Tool>(this.tools);
        }
    }

    private static class AllowAll implements PermissionEngine {

        public PermissionDecision evaluate(PermissionRequest request) {
            return new PermissionDecision(PermissionOutcome.ALLOW, "recovery test");
        }

        public void record(PermissionRequest request, PermissionDecision decision) {
        }

        public void addRule(PermissionRule rule) {
        }

        public void clearRules() {
        }
    }

    private static class AutoApprove implements ApprovalHandler {

        public boolean approve(PermissionRequest request) {
            return true;
        }
    }

    private static class RecordingListener implements AgentListener {

        private final CountDownLatch done;
        private volatile AgentState finalState;
        private volatile String error;

        RecordingListener(CountDownLatch latch) {
            this.done = latch;
        }

        public void onEvent(AgentEvent event) {
        }

        public void onState(AgentRun run) {
            this.finalState = run.getState();
        }

        public void onOutput(String text) {
        }

        public void onComplete(AgentRun run) {
            this.finalState = run.getState();
            this.done.countDown();
        }

        public void onError(String message) {
            this.error = message;
            this.done.countDown();
        }
    }
}
