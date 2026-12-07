package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Native Gemini request shape, SSE/JSON decoding, safety and error paths. */
class GeminiAdapterTest {

    private static final String MODELS = "{\"models\":[{\"name\":\"models/gemini-test\","
            + "\"displayName\":\"Gemini Test\"}]}";

    private static final String STREAM =
            "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Hello\"}]},"
            + "\"finishReason\":\"STOP\"}],\"usageMetadata\":{\"promptTokenCount\":10,"
            + "\"candidatesTokenCount\":4,\"cachedContentTokenCount\":2}}\n\n"
            + "data: {\"candidates\":[{\"content\":{\"parts\":[{\"functionCall\":"
            + "{\"name\":\"lookup\",\"args\":{\"q\":\"x\"}}}]},\"finishReason\":\"STOP\"}],"
            + "\"usageMetadata\":{\"promptTokenCount\":10,\"candidatesTokenCount\":9}}\n\n";

    private static final String NON_STREAM = "{\"candidates\":[{\"content\":{\"parts\":["
            + "{\"text\":\"Done\"},{\"functionCall\":{\"name\":\"lookup\","
            + "\"args\":{\"q\":\"x\"}}}]},\"finishReason\":\"STOP\"}],"
            + "\"usageMetadata\":{\"promptTokenCount\":2,\"candidatesTokenCount\":3}}";

    @Test
    void discoversModelsStripsTheModelsPrefixAndUsesTheApiKeyHeader() throws Exception {
        StubHandler handler = new StubHandler();
        handler.modelsJson = MODELS;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(descriptor(server.baseUrl()), store());
            ProviderAccount account = account();
            List<ModelDescriptor> models = adapter.discoverModels(account)
                    .toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(1, models.size());
            assertEquals("gemini-test", models.get(0).getId());
            assertEquals("Gemini Test", models.get(0).getDisplayName());
            ProviderHealth health = adapter.health(account)
                    .toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertTrue(health.isHealthy());
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesStreamingTextFunctionCallUsageAndFinish() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            HttpInferenceHandle handle = (HttpInferenceHandle) adapter.execute(
                    request(account(), true), listener);
            assertNotNull(handle);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("Hello", text(listener, InferenceChunk.DELTA));
            String toolJson = first(listener, InferenceChunk.TOOL_CALL).getToolCallJson();
            assertEquals("lookup", Json.object(toolJson).get("name"));
            assertEquals("{\"q\":\"x\"}", Json.object(toolJson).get("arguments"));
            TokenUsage usage = first(listener, InferenceChunk.USAGE).getUsage();
            assertEquals(10, usage.getPromptTokens());
            assertEquals(4, usage.getCompletionTokens());
            assertEquals(2, usage.getCachedTokens());
            assertEquals("stop", first(listener, InferenceChunk.DONE).getFinishReason());
            assertTrue(listener.complete);
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesNonStreamingParts() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = NON_STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("Done", text(listener, InferenceChunk.DELTA));
            assertEquals("lookup",
                    Json.object(first(listener, InferenceChunk.TOOL_CALL).getToolCallJson())
                            .get("name"));
            assertEquals("stop", first(listener, InferenceChunk.DONE).getFinishReason());
        } finally {
            server.stop();
        }
    }

    @Test
    void serializesContentsSystemToolsAndFunctionResponses() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = NON_STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(descriptor(server.baseUrl()), store());
            InferenceRequest request = request(account(), false);
            RequestMessage assistant = new RequestMessage("assistant", "Inspecting.");
            assistant.getToolCalls().add(new ToolCall("call_1", "read_file",
                    "{\"path\":\"note.txt\"}"));
            request.getMessages().add(assistant);
            RequestMessage result = new RequestMessage("tool", "file contents");
            result.setToolCallId("call_1");
            result.setToolName("read_file");
            request.getMessages().add(result);
            request.setToolsJson("[{\"type\":\"function\",\"function\":{"
                    + "\"name\":\"read_file\",\"description\":\"Read a file\","
                    + "\"parameters\":{\"type\":\"object\",\"title\":\"Read\","
                    + "\"additionalProperties\":false,\"properties\":{\"path\":"
                    + "{\"type\":\"string\",\"description\":\"Path\"}},\"required\":[\"path\"]}}}]");

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            String body = handler.requestBody;
            assertTrue(body.contains("\"systemInstruction\""), body);
            assertTrue(body.contains("\"functionDeclarations\""), body);
            assertTrue(body.contains("\"functionResponse\""), body);
            assertTrue(body.contains("\"name\":\"read_file\""), body);
            assertTrue(body.contains("\"role\":\"model\""), body);
            assertFalse(body.contains("additionalProperties"), body);
            assertFalse(body.contains("\"title\""), body);
            assertTrue(body.contains("\"required\":[\"path\"]"), body);
        } finally {
            server.stop();
        }
    }

    @Test
    void safetyBlockBecomesAContentFilterFailureWithoutEchoingThePrompt() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{\"promptFeedback\":{\"blockReason\":\"SAFETY\","
                + "\"blockReasonMessage\":\"secret prompt text\"}}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            assertTrue(listener.error instanceof ProviderFailure);
            ProviderFailure failure = (ProviderFailure) listener.error;
            assertEquals(ProviderErrorKind.CONTENT_FILTER, failure.getKind());
            assertFalse(failure.getMessage().contains("secret"));
        } finally {
            server.stop();
        }
    }

    @Test
    void httpErrorKeepsStatusButNeverEchoesTheCredential() throws Exception {
        StubHandler handler = new StubHandler();
        handler.status = 403;
        handler.responseBody = "{\"error\":{\"message\":\"denied for sk-test\"}}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            String message = listener.error.getMessage();
            assertTrue(message.contains("403"), message);
            assertFalse(message.contains("sk-test"), message);
            assertFalse(message.contains("denied"), message);
        } finally {
            server.stop();
        }
    }

    @Test
    void cancellationStopsChunkDelivery() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody =
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"one\"}]}}]}\n\n"
                + "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"two\"}]}}]}\n\n"
                + "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"three\"}]}}]}\n\n";
        handler.chunked = true;
        handler.delayMillis = 120;
        handler.initialDelayMillis = 300;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            listener.cancelOnFirstDelta = true;
            HttpInferenceHandle handle = (HttpInferenceHandle) adapter.execute(
                    request(account(), true), listener);
            listener.handle = handle;
            long deadline = System.currentTimeMillis() + 5000;
            while (!handle.isDone() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertTrue(handle.isCancelled());
            int delivered = listener.chunks.size();
            Thread.sleep(300);
            assertEquals(delivered, listener.chunks.size());
            assertFalse(listener.complete);
        } finally {
            server.stop();
        }
    }

    private static ProviderDescriptor descriptor(String baseUrl) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("gemini-test");
        descriptor.setProtocol("gemini");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath("/v1beta/models");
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
        request.setModelId("gemini-test");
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
