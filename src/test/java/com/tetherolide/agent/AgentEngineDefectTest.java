package com.tetherolide.agent;

import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.policy.PermissionDecision;
import com.tetherolide.policy.PermissionEngine;
import com.tetherolide.policy.PermissionOutcome;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.policy.PermissionRule;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Regression tests for agent loop, plan and resume defects. */
public class AgentEngineDefectTest {

    private static final String ECHO_ARGUMENTS = "{\"text\":\"ok\"}";
    private static final String ECHO_CALL =
        "{\"name\":\"echo\",\"arguments\":\"{\\\"text\\\":\\\"ok\\\"}\"}";

    public AgentEngineDefectTest() {
    }

    @Test
    public void deniedAskApprovalReturnsToTheModelWithoutOverflow() {
        RecordingStore store = new RecordingStore();
        AgentRun run = store.addRun(AgentState.PAUSED);
        store.addCheckpoint(run.getId(), 0L, "{\"iteration\":0,\"staging\":\"\"}");
        AgentRequest request = requestFor(run, new CallOnceThenAnswer(), echoTools(),
            new AskEngine(), new DenyApproval());
        request.setBudget(budget(3, 5));

        new AgentExecutionTask(request, store, new SilentListener(), new CacheMetrics()).run();

        Assertions.assertEquals(AgentState.COMPLETED, run.getState());
    }

    @Test
    public void modelTimeoutFailsWithoutRecursing() {
        RecordingStore store = new RecordingStore();
        AgentRun run = store.addRun(AgentState.PAUSED);
        store.addCheckpoint(run.getId(), 0L, "{\"iteration\":0,\"staging\":\"\"}");
        AgentRequest request = requestFor(run, new HangingAdapter(), echoTools(),
            new AllowAll(), new AutoApprove());
        request.setBudget(budget(2, 5));
        SilentListener listener = new SilentListener();

        new AgentExecutionTask(request, store, listener, new CacheMetrics()).run();

        Assertions.assertEquals(AgentState.FAILED, run.getState());
        Assertions.assertNotNull(listener.error);
    }

    @Test
    public void deniedToolDoesNotCompleteThePlanStep() {
        RecordingStore store = new RecordingStore();
        AgentRun run = store.addRun(AgentState.PAUSED);
        store.addCheckpoint(run.getId(), 0L, "{\"iteration\":0,\"staging\":\"\"}");
        AgentRequest request = requestFor(run, new AlwaysCallAdapter(), echoTools(),
            new DenyAll(), new AutoApprove());
        request.setBudget(budget(2, 5));

        new AgentExecutionTask(request, store, new SilentListener(), new CacheMetrics()).run();

        Assertions.assertEquals(AgentState.FAILED, run.getState());
        Assertions.assertEquals(0, store.countEvents("plan_step_completed"));
        Assertions.assertTrue(store.countEvents("plan_step_failed") > 0);
    }

    @Test
    public void resumeReplaysStoredToolResultsToTheModel() throws Exception {
        RecordingStore store = new RecordingStore();
        AgentRun run = store.addRun(AgentState.PAUSED);
        store.addCheckpoint(run.getId(), 1L, "{\"iteration\":1,\"staging\":\"tool\"}");
        String key = toolKey(run.getId(), "echo", ECHO_ARGUMENTS);
        store.addEvent(run.getId(), "tool_result",
            "{\"key\":\"" + key + "\",\"tool\":\"echo\",\"result\":\"stored-ok\"}");
        CountingTool echo = new CountingTool();
        SimpleToolRegistry tools = new SimpleToolRegistry();
        tools.register(echo);
        CapturingAdapter adapter = new CapturingAdapter();
        AgentRequest request = requestFor(run, adapter, tools, new AllowAll(), new AutoApprove());
        request.setBudget(budget(4, 5));

        new AgentExecutionTask(request, store, new SilentListener(), new CacheMetrics()).run();

        Assertions.assertEquals(0, echo.calls.get(), "the stored call was executed again");
        Assertions.assertEquals(1, store.countEvents("skipped_duplicate"));
        Assertions.assertTrue(adapter.firstRequestContains("echo: stored-ok"),
            "the resumed request lost the stored tool result");
    }

    @Test
    public void activePlanStepIsResetOnResumeSoDependentsCanRun() {
        RecordingStore store = new RecordingStore();
        AgentRun run = store.addRun(AgentState.PAUSED);
        AgentPlan plan = new AgentPlan();
        PlanStep first = new PlanStep();
        first.setId("s1");
        first.setStatus(PlanStep.STATUS_ACTIVE);
        plan.getSteps().add(first);
        PlanStep second = new PlanStep();
        second.setId("s2");
        second.getDependsOn().add("s1");
        plan.getSteps().add(second);
        run.setMetadataJson(AgentPlan.storeInMetadata("{}", plan));
        store.saveRun(run);
        store.addCheckpoint(run.getId(), 1L, "{\"iteration\":1,\"staging\":\"\"}");
        AgentRequest request = requestFor(run, new AnswerOnlyAdapter(), echoTools(),
            new AllowAll(), new AutoApprove());
        request.setBudget(budget(3, 5));

        new AgentExecutionTask(request, store, new SilentListener(), new CacheMetrics()).run();

        AgentPlan reloaded = AgentPlan.loadFromMetadata(
            store.loadRun(run.getId()).getMetadataJson());
        Assertions.assertNotNull(reloaded);
        Assertions.assertEquals(PlanStep.STATUS_COMPLETED, reloaded.find("s1").getStatus());
    }

    private static AgentBudget budget(int iterations, int timeoutSeconds) {
        AgentBudget budget = new AgentBudget();
        budget.setMaxIterations(iterations);
        budget.setTimeoutSeconds(timeoutSeconds);
        return budget;
    }

    private static SimpleToolRegistry echoTools() {
        SimpleToolRegistry tools = new SimpleToolRegistry();
        tools.register(new CountingTool());
        return tools;
    }

    private static AgentRequest requestFor(AgentRun run, ProviderAdapter adapter,
                                           SimpleToolRegistry tools, PermissionEngine permissions,
                                           ApprovalHandler approvals) {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("engine-defect-fake");
        AgentRequest request = new AgentRequest();
        request.setTask(run.getTask());
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setAccount(account);
        request.setModelId("engine-defect-model");
        request.setAdapter(adapter);
        request.setResumeRun(run);
        request.setTools(tools);
        request.setPermissions(permissions);
        request.setApprovals(approvals);
        return request;
    }

    private static String toolKey(UUID runId, String tool, String arguments) throws Exception {
        String value = runId.toString() + ":" + tool + ":" + arguments;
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

    private static void emitToolCall(String call, StreamListener listener) {
        InferenceChunk tool = new InferenceChunk();
        tool.setType(InferenceChunk.TOOL_CALL);
        tool.setToolCallJson(call);
        listener.onChunk(tool);
    }

    private static void finish(StreamListener listener) {
        InferenceChunk finished = new InferenceChunk();
        finished.setType(InferenceChunk.DONE);
        finished.setFinishReason("stop");
        listener.onChunk(finished);
        listener.onComplete();
    }

    private static void emitAnswer(StreamListener listener) {
        InferenceChunk answer = new InferenceChunk();
        answer.setType(InferenceChunk.DELTA);
        answer.setText("done");
        listener.onChunk(answer);
    }

    private abstract static class NoNetworkAdapter implements ProviderAdapter {

        public com.tetherolide.domain.ProviderDescriptor descriptor() {
            com.tetherolide.domain.ProviderDescriptor descriptor =
                new com.tetherolide.domain.ProviderDescriptor();
            descriptor.setId("engine-defect-fake");
            return descriptor;
        }

        public java.util.concurrent.CompletionStage<Void> validate(ProviderAccount account) {
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }

        public java.util.concurrent.CompletionStage<List<com.tetherolide.domain.ModelDescriptor>>
                discoverModels(ProviderAccount account) {
            return java.util.concurrent.CompletableFuture.completedFuture(
                new ArrayList<com.tetherolide.domain.ModelDescriptor>());
        }

        public java.util.concurrent.CompletionStage<com.tetherolide.domain.ModelCapabilities>
                capabilities(ProviderAccount account, String modelId) {
            return java.util.concurrent.CompletableFuture.completedFuture(
                new com.tetherolide.domain.ModelCapabilities());
        }
    }

    private static final class CallOnceThenAnswer extends NoNetworkAdapter {

        private int executions;

        CallOnceThenAnswer() {
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            this.executions++;
            if (this.executions == 1) {
                emitToolCall(ECHO_CALL, listener);
            } else {
                emitAnswer(listener);
            }
            finish(listener);
            return new CompletedHandle();
        }
    }

    private static final class AlwaysCallAdapter extends NoNetworkAdapter {

        private int executions;

        AlwaysCallAdapter() {
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            this.executions++;
            emitToolCall("{\"name\":\"echo\",\"arguments\":\"{\\\"text\\\":\\\"call-"
                + this.executions + "\\\"}\"}", listener);
            finish(listener);
            return new CompletedHandle();
        }
    }

    private static final class AnswerOnlyAdapter extends NoNetworkAdapter {

        AnswerOnlyAdapter() {
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            emitAnswer(listener);
            finish(listener);
            return new CompletedHandle();
        }
    }

    private static final class HangingAdapter extends NoNetworkAdapter {

        HangingAdapter() {
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            return new CompletedHandle();
        }
    }

    private static final class CapturingAdapter extends NoNetworkAdapter {

        private InferenceRequest firstRequest;
        private int executions;

        CapturingAdapter() {
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            this.executions++;
            if (this.executions == 1) {
                this.firstRequest = request;
                emitToolCall(ECHO_CALL, listener);
            } else {
                emitAnswer(listener);
            }
            finish(listener);
            return new CompletedHandle();
        }

        boolean firstRequestContains(String needle) {
            if (this.firstRequest == null) {
                return false;
            }
            List<RequestMessage> messages = this.firstRequest.getMessages();
            for (int index = 0; index < messages.size(); index++) {
                String content = messages.get(index).getContent();
                if (content != null && content.contains(needle)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final class CompletedHandle implements InferenceHandle {

        CompletedHandle() {
        }

        public void cancel() {
        }

        public boolean isCancelled() {
            return false;
        }

        public boolean isDone() {
            return true;
        }
    }

    private static final class CountingTool implements Tool {

        private final AtomicInteger calls = new AtomicInteger();

        CountingTool() {
        }

        public String name() {
            return "echo";
        }

        public String description() {
            return "counts executions";
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\"}";
        }

        public ToolResult execute(String argumentsJson) {
            this.calls.incrementAndGet();
            return ToolResult.success("echo-ok");
        }
    }

    private static final class AllowAll implements PermissionEngine {

        AllowAll() {
        }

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

    private static final class DenyAll implements PermissionEngine {

        DenyAll() {
        }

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

    private static final class AskEngine implements PermissionEngine {

        AskEngine() {
        }

        public PermissionDecision evaluate(PermissionRequest request) {
            return new PermissionDecision(PermissionOutcome.ASK, "needs approval");
        }

        public void record(PermissionRequest request, PermissionDecision decision) {
        }

        public void addRule(PermissionRule rule) {
        }

        public void clearRules() {
        }
    }

    private static final class AutoApprove implements ApprovalHandler {

        AutoApprove() {
        }

        public boolean approve(PermissionRequest request) {
            return true;
        }
    }

    private static final class DenyApproval implements ApprovalHandler {

        DenyApproval() {
        }

        public boolean approve(PermissionRequest request) {
            return false;
        }
    }

    private static final class SilentListener implements AgentListener {

        private volatile String error;

        SilentListener() {
        }

        public void onEvent(AgentEvent event) {
        }

        public void onState(AgentRun run) {
        }

        public void onOutput(String text) {
        }

        public void onComplete(AgentRun run) {
        }

        public void onError(String message) {
            this.error = message;
        }
    }

    private static final class RecordingStore implements AgentStore {

        private final Map<UUID, AgentRun> runs = new LinkedHashMap<UUID, AgentRun>();
        private final Map<UUID, ArrayList<AgentEvent>> events =
            new LinkedHashMap<UUID, ArrayList<AgentEvent>>();
        private final Map<UUID, Checkpoint> checkpoints =
            new LinkedHashMap<UUID, Checkpoint>();

        RecordingStore() {
        }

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
            run.setTask("engine defect task");
            this.runs.put(run.getId(), run);
            return run;
        }

        void addCheckpoint(UUID runId, long sequence, String stateJson) {
            Checkpoint checkpoint = new Checkpoint();
            checkpoint.setRunId(runId);
            checkpoint.setSequence(sequence);
            checkpoint.setStateJson(stateJson);
            checkpoint.setIdempotencyKey("key-" + sequence);
            this.checkpoints.put(runId, checkpoint);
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
    }
}
