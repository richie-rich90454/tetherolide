package com.tetherolide.conversation;

import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.policy.DefaultPermissionEngine;
import com.tetherolide.policy.PermissionRequest;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.Json;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.provider.ToolCall;
import com.tetherolide.conversation.ChatToolRunner.HandleListener;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies that Chat executes only policy-approved native tool requests and resumes inference. */
public final class ChatToolRunnerTest {

    @Test
    public void completedHandleWithoutFinalCallbackStillHonorsTheTurnTimeout()
            throws InterruptedException {
        long start = System.nanoTime();
        boolean completed = ChatToolRunner.awaitCompletion(new CompletedHandle(),
            new CountDownLatch(1), new AtomicBoolean(false), 600, TimeUnit.MILLISECONDS);
        long elapsed = System.nanoTime() - start;

        Assertions.assertFalse(completed);
        Assertions.assertTrue(elapsed < TimeUnit.MILLISECONDS.toNanos(1100),
            "A missing completion callback must not extend the configured timeout.");
    }

    @Test
    public void executesReadToolAndFeedsItsResultIntoTheNextModelTurn() throws Exception {
        Path workspace = Files.createTempDirectory("tetherolide-chat-tools-");
        RecordingTool tool = new RecordingTool("read_file", "read");
        SimpleToolRegistry tools = registry(tool);
        ScriptedAdapter adapter = new ScriptedAdapter("read_file", "note.txt");
        RecordingListener listener = new RecordingListener();
        RecordingHistory history = new RecordingHistory();
        InferenceRequest request = request();

        new ChatToolRunner().run(request, adapter, tools, new DefaultPermissionEngine(),
            new RejectApproval(), workspace.toString(), listener, new IgnoreHandle(),
            new AtomicBoolean(false), history);

        Assertions.assertEquals(1, tool.executions);
        Assertions.assertEquals(2, adapter.turns);
        Assertions.assertTrue(listener.text.toString().contains("Finished with the file."));
        Assertions.assertEquals(1, listener.completions);
        Assertions.assertEquals("assistant", request.getMessages().get(1).getRole());
        Assertions.assertEquals(1, request.getMessages().get(1).getToolCalls().size());
        RequestMessage result = request.getMessages().get(2);
        Assertions.assertEquals("tool", result.getRole());
        Assertions.assertEquals("call-1", result.getToolCallId());
        Assertions.assertEquals("read_file", result.getToolName());
        Assertions.assertEquals("fixture file body", result.getContent());
        Assertions.assertEquals(1, history.calls.size());
        Assertions.assertEquals("call-1", history.calls.get(0).getId());
        Assertions.assertEquals(1, history.results.size());
        Assertions.assertEquals("fixture file body", history.results.get(0));
        Files.deleteIfExists(workspace);
    }

    @Test
    public void writeToolWaitsForApprovalAndADeclinePreventsExecution() throws Exception {
        Path workspace = Files.createTempDirectory("tetherolide-chat-approval-");
        RecordingTool tool = new RecordingTool("write_file", "write");
        ScriptedAdapter adapter = new ScriptedAdapter("write_file", "note.txt");
        RecordingListener listener = new RecordingListener();
        RecordingApproval approval = new RecordingApproval(false);

        new ChatToolRunner().run(request(), adapter, registry(tool), new DefaultPermissionEngine(),
            approval, workspace.toString(), listener, new IgnoreHandle(),
            new AtomicBoolean(false));

        Assertions.assertEquals(1, approval.requests);
        Assertions.assertEquals(0, tool.executions);
        Assertions.assertTrue(adapter.lastRequest.getMessages().get(2).isToolError());
        Assertions.assertTrue(adapter.lastRequest.getMessages().get(2).getContent()
            .startsWith("Denied:"));
        Assertions.assertEquals(1, listener.completions);
        Files.deleteIfExists(workspace);
    }

    @Test
    public void moveOutsideWorkspaceIsDeniedBeforeApprovalOrExecution() throws Exception {
        Path workspace = Files.createTempDirectory("tetherolide-chat-move-");
        RecordingTool tool = new RecordingTool("move_file", "move");
        ScriptedAdapter adapter = new ScriptedAdapter("move_file",
            "{\"from\":\"inside.txt\",\"to\":\"../outside.txt\"}", true);
        RecordingListener listener = new RecordingListener();
        RecordingApproval approval = new RecordingApproval(true);

        new ChatToolRunner().run(request(), adapter, registry(tool), new DefaultPermissionEngine(),
            approval, workspace.toString(), listener, new IgnoreHandle(),
            new AtomicBoolean(false));

        Assertions.assertEquals(0, approval.requests);
        Assertions.assertEquals(0, tool.executions);
        Assertions.assertTrue(adapter.lastRequest.getMessages().get(2).isToolError());
        Assertions.assertTrue(adapter.lastRequest.getMessages().get(2).getContent()
            .startsWith("Denied:"));
        Files.deleteIfExists(workspace);
    }

    private InferenceRequest request() {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(new ProviderAccount());
        request.setModelId("fixture-model");
        request.getMessages().add(new RequestMessage("user", "Read note.txt"));
        return request;
    }

    private SimpleToolRegistry registry(Tool tool) {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        registry.register(tool);
        return registry;
    }

    private static final class RecordingTool implements Tool {
        private final String toolName;
        private final String operation;
        private int executions;

        RecordingTool(String name, String action) {
            this.toolName = name;
            this.operation = action;
        }

        public String name() {
            return toolName;
        }

        public String description() {
            return "A fixture tool.";
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\",\"properties\":{"
                + "\"path\":{\"type\":\"string\"}},\"required\":[\"path\"]}";
        }

        public ToolResult execute(String argumentsJson) {
            executions++;
            return ToolResult.success("fixture file body");
        }
    }

    private static final class ScriptedAdapter implements ProviderAdapter {
        private final String toolName;
        private final String arguments;
        private int turns;
        private InferenceRequest lastRequest;

        ScriptedAdapter(String name, String pathValue) {
            this.toolName = name;
            this.arguments = "{\"path\":" + Json.quote(pathValue) + "}";
        }

        ScriptedAdapter(String name, String argumentsValue, boolean rawArguments) {
            this.toolName = name;
            this.arguments = argumentsValue;
        }

        public ProviderDescriptor descriptor() {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setProtocol("openai-compatible");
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
            turns++;
            lastRequest = request;
            if (turns == 1) {
                InferenceChunk call = new InferenceChunk();
                call.setType(InferenceChunk.TOOL_CALL);
                call.setToolCallJson("{\"id\":\"call-1\",\"name\":"
                    + Json.quote(toolName) + ",\"arguments\":"
                    + Json.quote(arguments) + "}");
                listener.onChunk(call);
            } else {
                Assertions.assertEquals("tool", request.getMessages()
                    .get(request.getMessages().size() - 1).getRole());
                InferenceChunk delta = new InferenceChunk();
                delta.setType(InferenceChunk.DELTA);
                delta.setText("Finished with the file.");
                listener.onChunk(delta);
            }
            listener.onComplete();
            return new CompletedHandle();
        }
    }

    private static final class RecordingListener implements StreamListener {
        private final StringBuilder text = new StringBuilder();
        private int completions;

        public void onChunk(InferenceChunk chunk) {
            if (chunk != null && InferenceChunk.DELTA.equals(chunk.getType())) {
                text.append(chunk.getText());
            }
        }

        public void onError(Throwable error) {
            Assertions.fail(error);
        }

        public void onComplete() {
            completions++;
        }
    }

    private static final class RecordingHistory implements ChatToolRunner.ToolEventSink {
        private final List<ToolCall> calls = new ArrayList<ToolCall>();
        private final List<String> results = new ArrayList<String>();

        public void onToolCalls(List<ToolCall> values, String assistantText) {
            calls.addAll(values);
        }

        public void onToolResult(ToolCall call, String content, boolean error) {
            results.add(content);
        }
    }

    private static final class RecordingApproval implements ApprovalHandler {
        private final boolean allow;
        private int requests;

        RecordingApproval(boolean value) {
            this.allow = value;
        }

        public boolean approve(PermissionRequest request) {
            requests++;
            return allow;
        }
    }

    private static final class RejectApproval implements ApprovalHandler {
        public boolean approve(PermissionRequest request) {
            return false;
        }
    }

    private static final class IgnoreHandle implements HandleListener {
        public void onHandle(InferenceHandle handle) {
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
}
