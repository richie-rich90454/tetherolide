package com.tetherolide.failure;

import com.tetherolide.agent.AgentBudget;
import com.tetherolide.agent.AgentExecutionTask;
import com.tetherolide.agent.AgentListener;
import com.tetherolide.agent.AgentRequest;
import com.tetherolide.agent.ApprovalHandler;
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
import com.tetherolide.provider.StreamListener;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.tool.ToolResult;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Interrupted agent execution and duplicate tool suppression with named fakes. */
public class InterruptedAgentTest {

    private static final String TOOL_ARGUMENTS = "{\"text\":\"ok\"}";
    private static final String TOOL_CALL =
        "{\"name\":\"echo\",\"arguments\":\"{\\\"text\\\":\\\"ok\\\"}\"}";
    private static final String MARKER_CALL = "{\"name\":\"marker\",\"arguments\":\"{}\"}";

    @Test
    public void cancelledAgentReachesCancelledStateAndExecutesNoTool() throws Exception {
        CountingTool tool = new CountingTool("echo");
        MemoryAgentStore store = new MemoryAgentStore();
        RecordingListener listener = new RecordingListener();
        BlockingAdapter adapter = new BlockingAdapter(TOOL_CALL);
        AgentRequest request = newRequest(adapter, store, tool);
        AgentExecutionTask task = new AgentExecutionTask(
            request, store, listener, new CacheMetrics());
        Thread worker = new Thread(task, "failure-agent-cancel");
        worker.setDaemon(true);
        worker.start();
        try {
            Assertions.assertTrue(adapter.awaitStarted(10), "Agent did not reach inference");
            for (int attempt = 0; attempt < 300 && !adapter.handle().isCancelled(); attempt++) {
                task.cancel();
                Thread.sleep(10);
            }
            Assertions.assertTrue(adapter.handle().isCancelled());
            Assertions.assertTrue(adapter.awaitFinished(10), "Blocked stream did not release");
            worker.join(10000);
            Assertions.assertFalse(worker.isAlive());
            Assertions.assertEquals(AgentState.CANCELLED, task.getRun().getState());
            Assertions.assertEquals(AgentState.CANCELLED, listener.finalState());
            Assertions.assertEquals(0, tool.callCount());
            Assertions.assertEquals(0, store.countEvents("tool_result"));
            Assertions.assertNull(listener.error());
        } finally {
            if (adapter.handle() != null) {
                adapter.handle().cancel();
            }
            worker.join(2000);
        }
    }

    @Test
    public void recordedToolKeyPreventsDuplicateExecutionOnResume() throws Exception {
        CountingTool tool = new CountingTool("echo");
        CountingTool marker = new CountingTool("marker");
        MemoryAgentStore store = new MemoryAgentStore();
        RecordingListener listener = new RecordingListener();
        AgentRun resume = new AgentRun();
        resume.setState(AgentState.CREATED);
        AgentEvent prior = new AgentEvent();
        prior.setRunId(resume.getId());
        prior.setEventType("tool_result");
        prior.setPayloadJson("{\"key\":\"" + duplicateKey(resume.getId(), 2) + "\"}");
        store.events.add(prior);

        AgentRequest request = newRequest(new ScriptedAdapter(TOOL_CALL, MARKER_CALL), store, tool);
        request.getTools().register(marker);
        request.setResumeRun(resume);
        AgentExecutionTask task = new AgentExecutionTask(
            request, store, listener, new CacheMetrics());
        task.run();

        Assertions.assertEquals(AgentState.COMPLETED, task.getRun().getState());
        Assertions.assertEquals(AgentState.COMPLETED, listener.finalState());
        Assertions.assertEquals(1, tool.callCount());
        Assertions.assertEquals(1, marker.callCount());
        Assertions.assertEquals(1, store.countEvents("skipped_duplicate"));
        Assertions.assertNull(listener.error());
    }

    private static AgentRequest newRequest(ProviderAdapter adapter, MemoryAgentStore store,
                                           CountingTool tool) {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("failure-fake");
        AgentRequest request = new AgentRequest();
        request.setTask("failure fixture task");
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setAccount(account);
        request.setModelId("failure-model");
        request.setAdapter(adapter);
        SimpleToolRegistry tools = new SimpleToolRegistry();
        tools.register(tool);
        request.setTools(tools);
        request.setPermissions(new AllowAll());
        request.setApprovals(new AutoApprove());
        AgentBudget budget = new AgentBudget();
        budget.setTimeoutSeconds(5);
        budget.setMaxIterations(3);
        request.setBudget(budget);
        return request;
    }

    private static String duplicateKey(UUID runId, int iteration) throws Exception {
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

    private static final class ScriptedAdapter extends FakeAdapterBase {

        private final String echoCallJson;
        private final String markerCallJson;
        private int executions;

        ScriptedAdapter(String echoJson, String markerJson) {
            this.echoCallJson = echoJson;
            this.markerCallJson = markerJson;
        }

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
                call.setToolCallJson(this.echoCallJson);
                listener.onChunk(call);
                // A second, distinct key keeps the state machine able to continue.
                if (this.executions == 2) {
                    InferenceChunk nextCall = new InferenceChunk();
                    nextCall.setType(InferenceChunk.TOOL_CALL);
                    nextCall.setToolCallJson(this.markerCallJson);
                    listener.onChunk(nextCall);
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

    private static final class CountingTool implements Tool {

        private final String toolName;
        private final AtomicInteger calls = new AtomicInteger();

        CountingTool(String name) {
            this.toolName = name;
        }

        public String name() {
            return this.toolName;
        }

        public String description() {
            return "counts executions for cancellation tests";
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\"}";
        }

        public ToolResult execute(String argumentsJson) {
            this.calls.incrementAndGet();
            return ToolResult.success("echo-ok");
        }

        int callCount() {
            return this.calls.get();
        }
    }

    private static final class SimpleToolRegistry implements ToolRegistry {

        private final List<Tool> tools = new ArrayList<Tool>();

        public void register(Tool tool) {
            this.tools.add(tool);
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
            return this.tools;
        }
    }

    private static final class AllowAll implements PermissionEngine {

        public PermissionDecision evaluate(PermissionRequest request) {
            return new PermissionDecision(PermissionOutcome.ALLOW, "failure fixture");
        }

        public void record(PermissionRequest request, PermissionDecision decision) {
        }

        public void addRule(PermissionRule rule) {
        }

        public void clearRules() {
        }
    }

    private static final class AutoApprove implements ApprovalHandler {

        public boolean approve(PermissionRequest request) {
            return true;
        }
    }

    private static final class RecordingListener implements AgentListener {

        private volatile AgentState finalState;
        private volatile String error;

        public void onEvent(AgentEvent event) {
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

        AgentState finalState() {
            return this.finalState;
        }

        String error() {
            return this.error;
        }
    }

    private static final class MemoryAgentStore implements AgentStore {

        private final List<AgentEvent> events = new ArrayList<AgentEvent>();
        private volatile Checkpoint checkpoint;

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
            return this.events;
        }

        public void saveCheckpoint(Checkpoint value) {
            this.checkpoint = value;
        }

        public Checkpoint loadLatestCheckpoint(UUID runId) {
            return this.checkpoint;
        }

        int countEvents(String type) {
            int count = 0;
            for (int index = 0; index < this.events.size(); index++) {
                if (type.equals(this.events.get(index).getEventType())) {
                    count++;
                }
            }
            return count;
        }
    }
}
