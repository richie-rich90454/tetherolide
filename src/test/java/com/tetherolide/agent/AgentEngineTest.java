package com.tetherolide.agent;

import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.policy.DefaultPermissionEngine;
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
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests state transitions and a complete native tool-call execution. */
public class AgentEngineTest {

    @Test
    public void stateTransitionsAreValidated() {
        Assertions.assertTrue(AgentState.CREATED.canTransitionTo(AgentState.QUEUED));
        Assertions.assertFalse(AgentState.CREATED.canTransitionTo(AgentState.EXECUTING));
        Assertions.assertFalse(AgentState.COMPLETED.canTransitionTo(AgentState.QUEUED));
        Assertions.assertTrue(AgentState.EXECUTING.canTransitionTo(AgentState.COMPLETED));
    }

    @Test
    public void toolCallsAreExtractedFromStreamedJson() {
        String text = "{\"function\":{\"name\":\"write_file\","
            + "\"arguments\":\"{\\\"path\\\":\\\"a.txt\\\"}\"}}";
        List<ToolInvocation> calls = AgentJson.extractCalls(text);
        Assertions.assertEquals(1, calls.size());
        Assertions.assertEquals("write_file", calls.get(0).getName());
        Assertions.assertEquals("{\"path\":\"a.txt\"}", calls.get(0).getArguments());
    }

    @Test
    public void checkpointIterationIsReadFromNumericJson() {
        String stateJson = "{\"iteration\":2,\"staging\":\"tool\"}";
        Assertions.assertEquals(2, AgentJson.number(stateJson, "iteration"));
        Assertions.assertEquals(-1, AgentJson.number("{\"staging\":\"tool\"}", "iteration"));
    }

    @Test
    public void agentExecutesAnApprovedToolAndCompletes() {
        MemoryAgentStore store = new MemoryAgentStore();
        SimpleToolRegistry tools = new SimpleToolRegistry();
        tools.register(new EchoTool());
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("local-test");
        AgentRequest request = new AgentRequest();
        request.setTask("write a file");
        request.setWorkspace(System.getProperty("java.io.tmpdir"));
        request.setAccount(account);
        request.setModelId("test-model");
        request.setAdapter(new ToolCallAdapter());
        request.setTools(tools);
        request.setPermissions(new DefaultPermissionEngine());
        request.setApprovals(new AutoApprove());
        request.setBudget(new AgentBudget());
        RecordingListener listener = new RecordingListener();
        AgentExecutionTask task = new AgentExecutionTask(request, store, listener,
            new com.tetherolide.cache.CacheMetrics());
        task.run();
        Assertions.assertEquals(AgentState.COMPLETED, listener.finalState);
        Assertions.assertTrue(listener.toolResults > 0);
        Assertions.assertTrue(store.checkpoints > 0);
        Assertions.assertTrue(store.events.size() > 0);
    }

    private static class ToolCallAdapter implements ProviderAdapter {
        private int calls;
        public ProviderDescriptor descriptor() {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("local-test");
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
            if (calls == 0) {
                calls++;
                InferenceChunk call = new InferenceChunk();
                call.setType(InferenceChunk.TOOL_CALL);
                call.setToolCallJson("{\"name\":\"echo\",\"arguments\":\"{\\\"text\\\":\\\"ok\\\"}\"}");
                listener.onChunk(call);
            } else {
                InferenceChunk answer = new InferenceChunk();
                answer.setType(InferenceChunk.DELTA);
                answer.setText("finished");
                listener.onChunk(answer);
            }
            InferenceChunk done = new InferenceChunk();
            done.setType(InferenceChunk.DONE);
            listener.onChunk(done);
            listener.onComplete();
            return new ImmediateHandle();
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
            return "returns the supplied text";
        }
        public String inputSchemaJson() {
            return "{\"type\":\"object\"}";
        }
        public ToolResult execute(String argumentsJson) {
            return ToolResult.success("echo-ok");
        }
    }

    private static class AutoApprove implements ApprovalHandler {
        public boolean approve(com.tetherolide.policy.PermissionRequest request) {
            return true;
        }
    }

    private static class RecordingListener implements AgentListener {
        private AgentState finalState;
        private int toolResults;
        public void onEvent(AgentEvent event) {
            if ("tool_result".equals(event.getEventType())) {
                toolResults++;
            }
        }
        public void onState(AgentRun run) {
            finalState = run.getState();
        }
        public void onOutput(String text) {
        }
        public void onComplete(AgentRun run) {
            finalState = run.getState();
        }
        public void onError(String message) {
            Assertions.fail(message);
        }
    }

    private static class MemoryAgentStore implements AgentStore {
        private final List<AgentEvent> events = new ArrayList<AgentEvent>();
        private int checkpoints;
        public void saveRun(AgentRun run) {
        }
        public AgentRun loadRun(UUID runId) {
            return null;
        }
        public List<AgentRun> loadResumableRuns() {
            return new ArrayList<AgentRun>();
        }
        public void appendEvent(AgentEvent event) {
            events.add(event);
        }
        public List<AgentEvent> loadEvents(UUID runId) {
            return events;
        }
        public void saveCheckpoint(Checkpoint checkpoint) {
            checkpoints++;
        }
        public Checkpoint loadLatestCheckpoint(UUID runId) {
            return null;
        }
    }
}
