package com.tetherolide.conversation;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.policy.DefaultPermissionEngine;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.ProviderErrorKind;
import com.tetherolide.provider.ProviderFailure;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies the overall deadline, request isolation, bounded retry and backoff of ChatToolRunner. */
public final class ChatToolRunnerRetryDeadlineTest {

    @Test
    public void overallDeadlineStopsTheLoopBeforeTheFirstModelCall() {
        ScriptedAdapter adapter = new ScriptedAdapter("complete");
        RecordListener listener = new RecordListener();
        ChatToolRunner runner = new ChatToolRunner(0L, 1L);

        runner.run(request(), adapter, null, null, null, "", listener,
            new IgnoreHandle(), new AtomicBoolean(false));

        Assertions.assertEquals(0, adapter.turns);
        Assertions.assertEquals(1, listener.completions);
        Assertions.assertTrue(listener.error.contains("overall"),
            "The deadline error must be reported: " + listener.error);
    }

    @Test
    public void callerRequestIsNotMutatedByToolTurns() throws Exception {
        Path workspace = Files.createTempDirectory("tetherolide-chat-copy-");
        SimpleToolRegistry tools = new SimpleToolRegistry();
        tools.register(new ReadTool());
        ScriptedAdapter adapter = new ScriptedAdapter("tool-then-complete");
        RecordListener listener = new RecordListener();
        InferenceRequest request = request();

        new ChatToolRunner().run(request, adapter, tools, new DefaultPermissionEngine(),
            null, workspace.toString(), listener, new IgnoreHandle(),
            new AtomicBoolean(false));

        Assertions.assertEquals(1, request.getMessages().size(),
            "The caller-owned message list must not grow.");
        Assertions.assertEquals("Read note.txt", request.getMessages().get(0).getContent());
        Assertions.assertEquals(3, adapter.lastRequest.getMessages().size(),
            "The working copy should contain the assistant and tool messages.");
        Assertions.assertEquals(1, listener.completions);
        Files.deleteIfExists(workspace);
    }

    @Test
    public void retriesBeforeAnyOutputWasDelivered() {
        ScriptedAdapter adapter = new ScriptedAdapter("fail-once");
        RecordListener listener = new RecordListener();
        ChatToolRunner runner = new ChatToolRunner(600L, 1L);

        runner.run(request(), adapter, null, null, null, "", listener,
            new IgnoreHandle(), new AtomicBoolean(false));

        Assertions.assertEquals(2, adapter.turns);
        Assertions.assertTrue(listener.text.toString().contains("Recovered"));
        Assertions.assertEquals(1, listener.statuses.size());
        Assertions.assertTrue(listener.statuses.get(0).contains("retrying"));
        Assertions.assertEquals(1, listener.completions);
        Assertions.assertNull(listener.error);
    }

    @Test
    public void doesNotRetryAfterPartialOutput() {
        ScriptedAdapter adapter = new ScriptedAdapter("partial-then-fail");
        RecordListener listener = new RecordListener();
        ChatToolRunner runner = new ChatToolRunner(600L, 1L);

        runner.run(request(), adapter, null, null, null, "", listener,
            new IgnoreHandle(), new AtomicBoolean(false));

        Assertions.assertEquals(1, adapter.turns, "Partial output must not be duplicated.");
        Assertions.assertEquals("partial", listener.text.toString());
        Assertions.assertEquals(0, listener.statuses.size());
        Assertions.assertEquals(1, listener.completions);
        Assertions.assertTrue(listener.error.contains("connection reset"));
    }

    @Test
    public void doesNotRetryAuthenticationFailures() {
        ScriptedAdapter adapter = new ScriptedAdapter("auth-fail");
        RecordListener listener = new RecordListener();
        ChatToolRunner runner = new ChatToolRunner(600L, 1L);

        runner.run(request(), adapter, null, null, null, "", listener,
            new IgnoreHandle(), new AtomicBoolean(false));

        Assertions.assertEquals(1, adapter.turns);
        Assertions.assertEquals(0, listener.statuses.size());
        Assertions.assertEquals(1, listener.completions);
    }

    @Test
    public void backoffIsExponentialAndBounded() {
        Assertions.assertEquals(100L, ChatToolRunner.backoffMillis(0, 100L));
        Assertions.assertEquals(200L, ChatToolRunner.backoffMillis(1, 100L));
        Assertions.assertEquals(400L, ChatToolRunner.backoffMillis(2, 100L));
        Assertions.assertEquals(8000L, ChatToolRunner.backoffMillis(20, 100L));
        Assertions.assertEquals(0L, ChatToolRunner.backoffMillis(5, 0L));
    }

    private InferenceRequest request() {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(new ProviderAccount());
        request.setModelId("fixture-model");
        request.getMessages().add(new RequestMessage("user", "Read note.txt"));
        return request;
    }

    private static final class ReadTool implements Tool {
        public String name() {
            return "read_file";
        }

        public String description() {
            return "A fixture read tool.";
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\",\"properties\":{"
                + "\"path\":{\"type\":\"string\"}},\"required\":[\"path\"]}";
        }

        public ToolResult execute(String argumentsJson) {
            return ToolResult.success("fixture file body");
        }
    }

    private static final class ScriptedAdapter implements ProviderAdapter {
        private final String mode;
        private int turns;
        private InferenceRequest lastRequest;

        ScriptedAdapter(String value) {
            this.mode = value;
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
            if ("tool-then-complete".equals(mode)) {
                if (turns == 1) {
                    InferenceChunk call = new InferenceChunk();
                    call.setType(InferenceChunk.TOOL_CALL);
                    call.setToolCallJson("{\"id\":\"call-1\",\"name\":\"read_file\","
                        + "\"arguments\":\"{\\\"path\\\":\\\"note.txt\\\"}\"}");
                    listener.onChunk(call);
                } else {
                    delta(listener, "Finished.");
                }
                listener.onComplete();
            } else if ("fail-once".equals(mode)) {
                if (turns == 1) {
                    listener.onError(new IOException("connection reset"));
                } else {
                    delta(listener, "Recovered.");
                    listener.onComplete();
                }
            } else if ("partial-then-fail".equals(mode)) {
                delta(listener, "partial");
                listener.onError(new IOException("connection reset"));
            } else if ("auth-fail".equals(mode)) {
                listener.onError(new ProviderFailure(ProviderErrorKind.AUTH));
            } else {
                delta(listener, "Done.");
                listener.onComplete();
            }
            return new CompletedHandle();
        }

        private void delta(StreamListener listener, String text) {
            InferenceChunk chunk = new InferenceChunk();
            chunk.setType(InferenceChunk.DELTA);
            chunk.setText(text);
            listener.onChunk(chunk);
        }
    }

    private static final class RecordListener implements StreamListener {
        private final StringBuilder text = new StringBuilder();
        private final ArrayList<String> statuses = new ArrayList<String>();
        private String error;
        private int completions;

        public void onChunk(InferenceChunk chunk) {
            if (chunk == null) {
                return;
            }
            if (InferenceChunk.DELTA.equals(chunk.getType())) {
                text.append(chunk.getText());
            } else if (InferenceChunk.ERROR.equals(chunk.getType())) {
                error = chunk.getText();
            } else if ("status".equals(chunk.getType())) {
                statuses.add(chunk.getText());
            }
        }

        public void onError(Throwable failure) {
            error = failure == null ? "" : failure.getMessage();
        }

        public void onComplete() {
            completions++;
        }
    }

    private static final class IgnoreHandle implements ChatToolRunner.HandleListener {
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
