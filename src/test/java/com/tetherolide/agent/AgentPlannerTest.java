package com.tetherolide.agent;

import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.policy.DefaultPermissionEngine;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies model plans, deterministic fallback, resume and budget capping. */
public class AgentPlannerTest {

    private static final String TASK = "build the report";

    private static final String MODEL_PLAN = "{\"steps\":["
        + "{\"id\":\"s1\",\"description\":\"read inputs\",\"dependsOn\":[],\"risk\":\"low\"},"
        + "{\"id\":\"s2\",\"description\":\"write report\",\"dependsOn\":[\"s1\"],"
        + "\"risk\":\"high\"},"
        + "{\"id\":\"s3\",\"description\":\"verify report\",\"dependsOn\":[\"s2\"],"
        + "\"risk\":\"medium\"}]}";

    @Test
    public void modelPlanStepsExecuteInDependencyOrder() {
        PlanAdapter adapter = new PlanAdapter(MODEL_PLAN, calls3("s1", "s2", "s3"), "done");
        PlanRecordingListener listener = new PlanRecordingListener();
        AgentExecutionTask task = new AgentExecutionTask(makeRequest(adapter, new AgentBudget()),
            new PlanMemoryStore(), listener, new CacheMetrics());

        task.run();

        Assertions.assertEquals(AgentState.COMPLETED, listener.finalState);
        Assertions.assertNull(listener.error);
        Assertions.assertEquals("[s1, s2, s3]", starts(listener).toString());
        Assertions.assertEquals("[s1, s2, s3]", completes(listener).toString());
        Assertions.assertTrue(listener.events.get(0).getEventType().equals("plan")
            || listener.events.get(0).getEventType().equals("plan_created"));
        Assertions.assertTrue(eventTypes(listener).indexOf("plan_created")
            < eventTypes(listener).indexOf("plan_step_started"));
        String metadata = task.getRun().getMetadataJson();
        Assertions.assertTrue(metadata.contains("plan_v1"));
        AgentPlan stored = AgentPlan.loadFromMetadata(metadata);
        Assertions.assertNotNull(stored);
        Assertions.assertEquals(AgentPlanner.PLAN_SOURCE_MODEL, stored.getSource());
        Assertions.assertEquals(3, stored.getSteps().size());
        Assertions.assertEquals(PlanStep.STATUS_COMPLETED,
            stored.getSteps().get(2).getStatus());
    }

    @Test
    public void malformedPlanFallsBackDeterministically() {
        PlanAdapter adapter = new PlanAdapter("no usable json here", new ArrayList<String>(),
            "done");
        PlanRecordingListener listener = new PlanRecordingListener();
        AgentExecutionTask task = new AgentExecutionTask(makeRequest(adapter, new AgentBudget()),
            new PlanMemoryStore(), listener, new CacheMetrics());

        task.run();

        Assertions.assertEquals(AgentState.COMPLETED, listener.finalState);
        Assertions.assertNull(listener.error);
        Assertions.assertEquals(1, count(listener, "plan_created"));
        String payload = payload(listener, "plan_created");
        Assertions.assertTrue(payload.contains("\"source\":\"fallback\""));
        Assertions.assertTrue(payload.contains("\"steps\":3"));
        AgentPlan plan = AgentPlan.fromJson(AgentJson.field(payload, "plan"));
        Assertions.assertEquals(3, plan.getSteps().size());
        Assertions.assertEquals("s1", plan.getSteps().get(0).getId());
        Assertions.assertTrue(plan.getSteps().get(0).getDescription().contains(TASK));
        Assertions.assertEquals("[s1]", starts(listener).toString());
    }

    @Test
    public void resumeSkipsCompletedSteps() {
        AgentPlanner planner = new AgentPlanner();
        AgentPlan plan = planner.plan(TASK, "workspace", names(), new AgentBudget());
        plan.find("s1").setStatus(PlanStep.STATUS_COMPLETED);
        PlanMemoryStore store = new PlanMemoryStore();
        AgentRun run = new AgentRun();
        run.setState(AgentState.CREATED);
        run.setTask(TASK);
        run.setMetadataJson(AgentPlan.storeInMetadata("{}", plan));
        store.saveRun(run);
        AgentEvent done = new AgentEvent();
        done.setRunId(run.getId());
        done.setEventType("plan_step_completed");
        done.setPayloadJson("{\"id\":\"s1\"}");
        store.appendEvent(done);
        PlanAdapter adapter = new PlanAdapter("", calls2("s2", "s3"), "done");
        AgentRequest request = makeRequest(adapter, new AgentBudget());
        request.setResumeRun(run);
        PlanRecordingListener listener = new PlanRecordingListener();

        new AgentExecutionTask(request, store, listener, new CacheMetrics()).run();

        Assertions.assertEquals(AgentState.COMPLETED, listener.finalState);
        Assertions.assertNull(listener.error);
        Assertions.assertEquals("[s2, s3]", starts(listener).toString());
        Assertions.assertEquals("[s2, s3]", completes(listener).toString());
        Assertions.assertEquals(0, count(listener, "plan_created"));
    }

    @Test
    public void budgetCapLimitsNumberOfSteps() {
        String oversized = "{\"steps\":["
            + "{\"id\":\"a\",\"description\":\"one\",\"dependsOn\":[],\"risk\":\"low\"},"
            + "{\"id\":\"b\",\"description\":\"two\",\"dependsOn\":[\"a\"],\"risk\":\"low\"},"
            + "{\"id\":\"c\",\"description\":\"three\",\"dependsOn\":[\"b\"],\"risk\":\"low\"},"
            + "{\"id\":\"d\",\"description\":\"four\",\"dependsOn\":[\"c\"],\"risk\":\"low\"},"
            + "{\"id\":\"e\",\"description\":\"five\",\"dependsOn\":[\"d\"],\"risk\":\"low\"}]}";
        AgentBudget budget = new AgentBudget();
        budget.setMaxIterations(2);
        AgentPlanner planner = new AgentPlanner();

        AgentPlan plan = planner.plan(TASK, "workspace", names(), budget, oversized);

        Assertions.assertEquals(2, plan.getSteps().size());
        Assertions.assertEquals("a", plan.getSteps().get(0).getId());
        Assertions.assertEquals("b", plan.getSteps().get(1).getId());
        Assertions.assertEquals("[a]", plan.getSteps().get(1).getDependsOn().toString());
        Assertions.assertEquals(AgentPlanner.PLAN_SOURCE_MODEL, plan.getSource());
    }

    private ArrayList<String> names() {
        ArrayList<String> result = new ArrayList<String>();
        result.add("echo");
        result.add("write_file");
        return result;
    }

    private ArrayList<String> calls3(String first, String second, String third) {
        ArrayList<String> result = new ArrayList<String>();
        result.add(first);
        result.add(second);
        result.add(third);
        return result;
    }

    private ArrayList<String> calls2(String first, String second) {
        ArrayList<String> result = new ArrayList<String>();
        result.add(first);
        result.add(second);
        return result;
    }

    private AgentRequest makeRequest(ProviderAdapter adapter, AgentBudget budget) {
        AgentRequest request = new AgentRequest();
        request.setTask(TASK);
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("plan-test");
        request.setAccount(account);
        request.setModelId("plan-model");
        request.setAdapter(adapter);
        SimpleToolRegistry tools = new SimpleToolRegistry();
        tools.register(new EchoTool());
        request.setTools(tools);
        request.setPermissions(new DefaultPermissionEngine());
        request.setApprovals(new AutoApprove());
        request.setBudget(budget);
        return request;
    }

    private ArrayList<String> starts(PlanRecordingListener listener) {
        return ids(listener, "plan_step_started");
    }

    private ArrayList<String> completes(PlanRecordingListener listener) {
        return ids(listener, "plan_step_completed");
    }

    private ArrayList<String> ids(PlanRecordingListener listener, String type) {
        ArrayList<String> result = new ArrayList<String>();
        for (int index = 0; index < listener.events.size(); index++) {
            AgentEvent event = listener.events.get(index);
            if (type.equals(event.getEventType())) {
                result.add(AgentJson.field(event.getPayloadJson(), "id"));
            }
        }
        return result;
    }

    private ArrayList<String> eventTypes(PlanRecordingListener listener) {
        ArrayList<String> result = new ArrayList<String>();
        for (int index = 0; index < listener.events.size(); index++) {
            result.add(listener.events.get(index).getEventType());
        }
        return result;
    }

    private int count(PlanRecordingListener listener, String type) {
        int result = 0;
        ArrayList<String> types = eventTypes(listener);
        for (int index = 0; index < types.size(); index++) {
            if (type.equals(types.get(index))) {
                result++;
            }
        }
        return result;
    }

    private String payload(PlanRecordingListener listener, String type) {
        for (int index = 0; index < listener.events.size(); index++) {
            AgentEvent event = listener.events.get(index);
            if (type.equals(event.getEventType())) {
                return event.getPayloadJson();
            }
        }
        return "";
    }

    private static class PlanAdapter implements ProviderAdapter {
        private final String firstText;
        private final ArrayList<String> stepCalls;
        private final String finalAnswer;
        private int executions;

        PlanAdapter(String firstTextValue, ArrayList<String> stepCallsValue, String answerValue) {
            this.firstText = firstTextValue;
            this.stepCalls = stepCallsValue;
            this.finalAnswer = answerValue;
        }

        public ProviderDescriptor descriptor() {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("plan-test");
            return descriptor;
        }

        public CompletionStage<Void> validate(ProviderAccount account) {
            return CompletableFuture.completedFuture(null);
        }

        public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
            return CompletableFuture.completedFuture(new ArrayList<ModelDescriptor>());
        }

        public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account,
                String modelId) {
            return CompletableFuture.completedFuture(new ModelCapabilities());
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            this.executions++;
            if (this.executions == 1 && this.firstText.length() > 0) {
                emitText(listener, this.firstText);
                if (this.stepCalls.size() > 0) {
                    emitCall(listener, this.stepCalls.get(0));
                }
            } else if (this.executions - 1 < this.stepCalls.size()) {
                emitCall(listener, this.stepCalls.get(this.executions - 1));
            } else {
                emitText(listener, this.finalAnswer);
            }
            InferenceChunk done = new InferenceChunk();
            done.setType(InferenceChunk.DONE);
            listener.onChunk(done);
            listener.onComplete();
            return new ImmediateHandle();
        }

        private void emitText(StreamListener listener, String text) {
            InferenceChunk chunk = new InferenceChunk();
            chunk.setType(InferenceChunk.DELTA);
            chunk.setText(text);
            listener.onChunk(chunk);
        }

        private void emitCall(StreamListener listener, String stepId) {
            InferenceChunk chunk = new InferenceChunk();
            chunk.setType(InferenceChunk.TOOL_CALL);
            chunk.setToolCallJson("{\"name\":\"echo\",\"arguments\":"
                + "\"{\\\"step\\\":\\\"" + stepId + "\\\"}\"}");
            listener.onChunk(chunk);
        }
    }

    private static class ImmediateHandle implements InferenceHandle {
        private boolean cancelled;

        public void cancel() {
            this.cancelled = true;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        public boolean isDone() {
            return true;
        }
    }

    private static class EchoTool implements Tool {
        public String name() {
            return "echo";
        }

        public String description() {
            return "echoes the step label";
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\"}";
        }

        public ToolResult execute(String argumentsJson) {
            return ToolResult.success("echo-ok");
        }
    }

    private static class AutoApprove implements ApprovalHandler {
        public boolean approve(PermissionRequest request) {
            return true;
        }
    }

    private static class PlanRecordingListener implements AgentListener {
        private final ArrayList<AgentEvent> events = new ArrayList<AgentEvent>();
        private volatile AgentState finalState;
        private volatile String error;

        public void onEvent(AgentEvent event) {
            this.events.add(event);
        }

        public void onState(AgentRun run) {
            this.finalState = run.getState();
        }

        public void onOutput(String text) {
        }

        public void onComplete(AgentRun run) {
            this.finalState = run.getState();
        }

        public void onError(String message) {
            this.error = message;
        }
    }

    private static class PlanMemoryStore implements AgentStore {
        private final ArrayList<AgentEvent> events = new ArrayList<AgentEvent>();

        public void saveRun(AgentRun run) {
        }

        public AgentRun loadRun(UUID runId) {
            return null;
        }

        public List<AgentRun> loadResumableRuns() {
            return new ArrayList<AgentRun>();
        }

        public void appendEvent(AgentEvent event) {
            this.events.add(event);
        }

        public List<AgentEvent> loadEvents(UUID runId) {
            return new ArrayList<AgentEvent>(this.events);
        }

        public void saveCheckpoint(Checkpoint checkpoint) {
        }

        public Checkpoint loadLatestCheckpoint(UUID runId) {
            return null;
        }
    }
}
