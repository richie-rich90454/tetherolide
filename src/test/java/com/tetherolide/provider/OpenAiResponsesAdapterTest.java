package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** OpenAI Responses request serialization, SSE/JSON decoding and failures. */
class OpenAiResponsesAdapterTest {

    private static final String MODELS = "{\"data\":[{\"id\":\"gpt-test\"}]}";

    private static final String STREAM =
            "event: response.created\ndata: {\"type\":\"response.created\","
            + "\"response\":{\"status\":\"in_progress\"}}\n\n"
            + "event: response.output_text.delta\ndata: {\"type\":\"response.output_text.delta\","
            + "\"delta\":\"Hello\"}\n\n"
            + "event: response.output_item.added\ndata: {\"type\":\"response.output_item.added\","
            + "\"output_index\":0,\"item\":{\"id\":\"fc_1\",\"type\":\"function_call\","
            + "\"call_id\":\"call_1\",\"name\":\"get_weather\",\"arguments\":\"\"}}\n\n"
            + "event: response.function_call_arguments.delta\ndata: "
            + "{\"type\":\"response.function_call_arguments.delta\",\"item_id\":\"fc_1\","
            + "\"output_index\":0,\"delta\":\"{\\\"city\\\":\"}\n\n"
            + "event: response.function_call_arguments.delta\ndata: "
            + "{\"type\":\"response.function_call_arguments.delta\",\"item_id\":\"fc_1\","
            + "\"output_index\":0,\"delta\":\"\\\"Paris\\\"}\"}\n\n"
            + "event: response.function_call_arguments.done\ndata: "
            + "{\"type\":\"response.function_call_arguments.done\",\"item_id\":\"fc_1\","
            + "\"output_index\":0,\"arguments\":\"{\\\"city\\\":\\\"Paris\\\"}\"}\n\n"
            + "event: response.completed\ndata: {\"type\":\"response.completed\","
            + "\"response\":{\"status\":\"completed\",\"usage\":{\"input_tokens\":12,"
            + "\"output_tokens\":7,\"input_tokens_details\":{\"cached_tokens\":4}}}}\n\n";

    private static final String NON_STREAM = "{\"status\":\"completed\",\"output\":["
            + "{\"type\":\"message\",\"content\":[{\"type\":\"output_text\","
            + "\"text\":\"Complete answer\"}]},"
            + "{\"type\":\"function_call\",\"call_id\":\"call_2\",\"name\":\"lookup\","
            + "\"arguments\":\"{\\\"q\\\":\\\"x\\\"}\"}],"
            + "\"usage\":{\"input_tokens\":3,\"output_tokens\":5}}";

    @Test
    void discoversModelsAndReportsHealth() throws Exception {
        StubHandler handler = new StubHandler();
        handler.modelsJson = MODELS;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor(server.baseUrl()), store());
            ProviderAccount account = account();
            List<com.tetherolide.domain.ModelDescriptor> models = adapter.discoverModels(account)
                    .toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(1, models.size());
            assertEquals("gpt-test", models.get(0).getId());
            ProviderHealth health = adapter.health(account)
                    .toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertTrue(health.isHealthy());
            assertTrue(health.getCheckedAt() > 0);
            assertEquals("Bearer sk-test", handler.authorization);
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesStreamingTextToolCallUsageAndCompletion() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            HttpInferenceHandle handle = (HttpInferenceHandle) adapter.execute(
                    request(account(), true), listener);
            assertNotNull(handle);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertTrue(handle.isDone());
            assertEquals("Hello", text(listener, InferenceChunk.DELTA));
            String toolJson = first(listener, InferenceChunk.TOOL_CALL).getToolCallJson();
            assertEquals("get_weather", Json.object(toolJson).get("name"));
            assertEquals("{\"city\":\"Paris\"}", Json.object(toolJson).get("arguments"));
            TokenUsage usage = first(listener, InferenceChunk.USAGE).getUsage();
            assertEquals(12, usage.getPromptTokens());
            assertEquals(7, usage.getCompletionTokens());
            assertEquals(4, usage.getCachedTokens());
            assertEquals("stop", first(listener, InferenceChunk.DONE).getFinishReason());
            assertTrue(listener.complete);
            assertTrue(handler.requestBody.contains("\"stream\":true"));
            assertTrue(handler.requestBody.contains("\"input\":["));
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesNonStreamingOutputItems() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = NON_STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("Complete answer", text(listener, InferenceChunk.DELTA));
            String toolJson = first(listener, InferenceChunk.TOOL_CALL).getToolCallJson();
            assertEquals("lookup", Json.object(toolJson).get("name"));
            assertEquals("{\"q\":\"x\"}", Json.object(toolJson).get("arguments"));
            assertEquals("stop", first(listener, InferenceChunk.DONE).getFinishReason());
            assertFalse(handler.requestBody.contains("\"stream\""));
        } finally {
            server.stop();
        }
    }

    @Test
    void serializesInstructionsToolResultAndFlatTools() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = NON_STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor(server.baseUrl()), store());
            InferenceRequest request = request(account(), false);
            RequestMessage assistant = new RequestMessage("assistant", "Inspecting.");
            assistant.getToolCalls().add(new ToolCall("call_1", "read_file",
                    "{\"path\":\"note.txt\"}"));
            request.getMessages().add(assistant);
            RequestMessage result = new RequestMessage("tool", "file contents");
            result.setToolCallId("call_1");
            request.getMessages().add(result);
            request.setToolsJson("[{\"type\":\"function\",\"function\":{"
                    + "\"name\":\"read_file\",\"description\":\"Read a file\","
                    + "\"parameters\":{\"type\":\"object\"}}}]");

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            String body = handler.requestBody;
            assertTrue(body.contains("\"instructions\":\"Be brief\""), body);
            assertTrue(body.contains("\"type\":\"function_call_output\""), body);
            assertTrue(body.contains("\"call_id\":\"call_1\""), body);
            assertTrue(body.contains("\"type\":\"function\""), body);
            assertTrue(body.contains("\"name\":\"read_file\""), body);
            assertFalse(body.contains("\"function\":{"), body);
        } finally {
            server.stop();
        }
    }

    @Test
    void httpErrorKeepsStatusButNeverEchoesTheCredential() throws Exception {
        StubHandler handler = new StubHandler();
        handler.status = 401;
        handler.responseBody = "{\"error\":{\"message\":\"bad sk-test-credential\"}}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            String message = listener.error.getMessage();
            assertTrue(message.contains("401"), message);
            assertFalse(message.contains("sk-test"), message);
            assertFalse(message.contains("bad"), message);
        } finally {
            server.stop();
        }
    }

    @Test
    void streamErrorEventIsNormalizedWithoutProviderText() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "event: error\ndata: {\"type\":\"error\",\"error\":{"
                + "\"type\":\"rate_limit_error\",\"code\":\"rate_limit_exceeded\","
                + "\"message\":\"slow down sk-test-credential\"}}\n\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            assertTrue(listener.error instanceof ProviderFailure);
            ProviderFailure failure = (ProviderFailure) listener.error;
            assertEquals(ProviderErrorKind.RATE_LIMIT, failure.getKind());
            assertFalse(failure.getMessage().contains("sk-test"));
            assertFalse(failure.getMessage().contains("slow down"));
        } finally {
            server.stop();
        }
    }

    @Test
    void cancellationStopsChunkDelivery() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"one\"}\n\n"
                + "data: {\"type\":\"response.output_text.delta\",\"delta\":\"two\"}\n\n"
                + "data: {\"type\":\"response.output_text.delta\",\"delta\":\"three\"}\n\n";
        handler.chunked = true;
        handler.delayMillis = 120;
        handler.initialDelayMillis = 300;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            listener.cancelOnFirstDelta = true;
            HttpInferenceHandle handle = (HttpInferenceHandle) adapter.execute(
                    request(account(), true), listener);
            listener.handle = handle;
            waitUntilDone(handle);
            assertTrue(handle.isCancelled());
            int delivered = listener.chunks.size();
            Thread.sleep(300);
            assertEquals(delivered, listener.chunks.size());
            assertFalse(listener.complete);
            assertNull(listener.error);
        } finally {
            server.stop();
        }
    }

    private void waitUntilDone(HttpInferenceHandle handle) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (!handle.isDone() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(handle.isDone());
    }

    private static ProviderDescriptor descriptor(String baseUrl) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("responses-test");
        descriptor.setProtocol("openai-responses");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath("/v1/models");
        return descriptor;
    }

    private static MemoryCredentialStore store() throws Exception {
        MemoryCredentialStore store = new MemoryCredentialStore();
        store.store("key-1", "sk-test");
        return store;
    }

    private static ProviderAccount account() {
        ProviderAccount account = new ProviderAccount();
        account.setCredentialRef("key-1");
        return account;
    }

    private static InferenceRequest request(ProviderAccount account, boolean streaming) {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId("test-model");
        request.setStreaming(streaming);
        request.setSystemInstruction("Be brief");
        request.setTemperature(0.2);
        request.getMessages().add(new RequestMessage("user", "Hello"));
        return request;
    }

    private static InferenceChunk first(RecordingListener listener, String type) {
        for (int index = 0; index < listener.chunks.size(); index++) {
            InferenceChunk chunk = listener.chunks.get(index);
            if (type.equals(chunk.getType())) {
                return chunk;
            }
        }
        throw new AssertionError("Missing chunk type: " + type);
    }

    private static String text(RecordingListener listener, String type) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < listener.chunks.size(); index++) {
            InferenceChunk chunk = listener.chunks.get(index);
            if (type.equals(chunk.getType())) {
                result.append(chunk.getText());
            }
        }
        return result.toString();
    }
}
