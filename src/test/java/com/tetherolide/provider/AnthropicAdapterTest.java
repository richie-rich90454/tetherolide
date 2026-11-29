package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class AnthropicAdapterTest {

    private static final String MODELS = "{\"data\":[{\"id\":\"claude-test\","
            + "\"display_name\":\"Claude Test\"}]}";

    private static final String STREAM =
            "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"usage\":"
            + "{\"input_tokens\":20,\"cache_read_input_tokens\":5,"
            + "\"cache_creation_input_tokens\":3}}}\n\n"
            + "event: content_block_start\ndata: {\"type\":\"content_block_start\","
            + "\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}\n\n"
            + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\","
            + "\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello\"}}\n\n"
            + "event: content_block_start\ndata: {\"type\":\"content_block_start\","
            + "\"index\":1,\"content_block\":{\"type\":\"tool_use\",\"id\":\"toolu_1\","
            + "\"name\":\"lookup\",\"input\":{}}}\n\n"
            + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\","
            + "\"index\":1,\"delta\":{\"type\":\"input_json_delta\","
            + "\"partial_json\":\"{\\\"q\\\":\"}}\n\n"
            + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\","
            + "\"index\":1,\"delta\":{\"type\":\"input_json_delta\","
            + "\"partial_json\":\"\\\"x\\\"}\"}}\n\n"
            + "event: message_delta\ndata: {\"type\":\"message_delta\","
            + "\"delta\":{\"stop_reason\":\"tool_use\"},"
            + "\"usage\":{\"output_tokens\":9}}\n\n"
            + "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n";

    private static final String NON_STREAM = "{\"content\":[{\"type\":\"text\","
            + "\"text\":\"Done\"}],\"stop_reason\":\"end_turn\","
            + "\"usage\":{\"input_tokens\":2,\"output_tokens\":3}}";

    @Test
    void discoversModelsAndValidatesApiKeyHeader() throws Exception {
        StubHandler handler = new StubHandler();
        handler.modelsJson = MODELS;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            AnthropicAdapter adapter = new AnthropicAdapter(descriptor(server.baseUrl()), store());
            ProviderAccount account = account();
            List<com.tetherolide.domain.ModelDescriptor> models = adapter.discoverModels(account)
                    .toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(1, models.size());
            assertEquals("claude-test", models.get(0).getId());
            adapter.validate(account).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals("sk-ant-test", handler.apiKey);
            assertEquals("2023-06-01", handler.anthropicVersion);
            assertTrue(models.get(0).getCapabilities().isStreaming());
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesStreamingEventsAndCacheUsage() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            AnthropicAdapter adapter = new AnthropicAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            InferenceHandle handle = adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertTrue(handle.isDone());
            assertEquals("Hello", text(listener, InferenceChunk.DELTA));
            String toolJson = first(listener, InferenceChunk.TOOL_CALL).getToolCallJson();
            assertEquals("lookup", Json.object(toolJson).get("name"));
            assertEquals("{\"q\":\"x\"}", Json.object(toolJson).get("arguments"));
            TokenUsage firstUsage = first(listener, InferenceChunk.USAGE).getUsage();
            assertEquals(20, firstUsage.getPromptTokens());
            assertEquals(5, firstUsage.getCachedTokens());
            assertEquals(3, firstUsage.getCacheCreationTokens());
            TokenUsage secondUsage = second(listener, InferenceChunk.USAGE).getUsage();
            assertEquals(9, secondUsage.getCompletionTokens());
            assertEquals("tool_use", first(listener, InferenceChunk.DONE).getFinishReason());
            assertTrue(listener.complete);
            assertTrue(handler.requestBody.contains("\"system\":[{"));
            assertTrue(handler.requestBody.contains("\"cache_control\":{\"type\":\"ephemeral\"}"));
            assertTrue(handler.requestBody.contains("\"stream\":true"));
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesNonStreamingContentBlocks() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = NON_STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            AnthropicAdapter adapter = new AnthropicAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("Done", text(listener, InferenceChunk.DELTA));
            assertEquals("end_turn", first(listener, InferenceChunk.DONE).getFinishReason());
        } finally {
            server.stop();
        }
    }

    private static ProviderDescriptor descriptor(String baseUrl) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("anthropic-test");
        descriptor.setProtocol("anthropic");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath("/v1/models");
        return descriptor;
    }

    private static MemoryCredentialStore store() throws IOException {
        MemoryCredentialStore store = new MemoryCredentialStore();
        store.store("ant-1", "sk-ant-test");
        return store;
    }

    private static ProviderAccount account() {
        ProviderAccount account = new ProviderAccount();
        account.setCredentialRef("ant-1");
        return account;
    }

    private static InferenceRequest request(ProviderAccount account, boolean streaming) {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId("claude-test");
        request.setStreaming(streaming);
        request.setCachePrefix(true);
        request.setSystemInstruction("Be precise");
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

    private static InferenceChunk second(RecordingListener listener, String type) {
        int seen = 0;
        for (int index = 0; index < listener.chunks.size(); index++) {
            InferenceChunk chunk = listener.chunks.get(index);
            if (type.equals(chunk.getType())) {
                seen++;
                if (seen == 2) {
                    return chunk;
                }
            }
        }
        throw new AssertionError("Missing second chunk type: " + type);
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
