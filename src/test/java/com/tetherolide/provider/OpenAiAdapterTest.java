package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class OpenAiAdapterTest {

    private static final String MODELS = "{\"object\":\"list\",\"data\":["
            + "{\"id\":\"gpt-test\",\"owned_by\":\"fixture\"},"
            + "{\"id\":\"second-model\",\"owned_by\":\"fixture\"}]}";

    private static final String STREAM = "data: {\"id\":\"c1\",\"choices\":[{\"index\":0,"
            + "\"delta\":{\"content\":\"Hel\"},\"finish_reason\":null}]}\n\n"
            + "data: {\"id\":\"c1\",\"choices\":[{\"index\":0,"
            + "\"delta\":{\"content\":\"lo\"},\"finish_reason\":null}]}\n\n"
            + "data: {\"id\":\"c1\",\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":"
            + "[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\",\"function\":"
            + "{\"name\":\"get_weather\",\"arguments\":\"{\\\"city\\\":\"}}]},"
            + "\"finish_reason\":null}]}\n\n"
            + "data: {\"id\":\"c1\",\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":"
            + "[{\"index\":0,\"function\":{\"arguments\":\"\\\"Paris\\\"}\"}}]},"
            + "\"finish_reason\":\"tool_calls\"}]}\n\n"
            + "data: {\"id\":\"c1\",\"choices\":[],\"usage\":{\"prompt_tokens\":12,"
            + "\"completion_tokens\":7,\"prompt_tokens_details\":{\"cached_tokens\":4}}}\n\n"
            + "data: [DONE]\n\n";

    private static final String NON_STREAM = "{\"id\":\"c2\",\"choices\":[{\"index\":0,"
            + "\"message\":{\"role\":\"assistant\",\"content\":\"Complete answer\"},"
            + "\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":3,"
            + "\"completion_tokens\":5}}";

    @Test
    void discoversModelsWithConservativeCapabilities() throws Exception {
        StubHandler handler = new StubHandler();
        handler.modelsJson = MODELS;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
                    descriptor(server.baseUrl()), store());
            ProviderAccount account = account();
            List<ModelDescriptor> models = adapter.discoverModels(account)
                    .toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(2, models.size());
            assertEquals("gpt-test", models.get(0).getId());
            assertEquals("gpt-test", models.get(0).getDisplayName());
            assertTrue(models.get(0).getMetadataJson().contains("owned_by"));
            assertTrue(models.get(0).getCapabilities().isStreaming());
            assertFalse(models.get(0).getCapabilities().isTools());
            assertTrue(models.get(0).getCapabilities().isStreamingKnown());
            assertFalse(models.get(0).getCapabilities().isToolsKnown());
            assertEquals("Bearer sk-test", handler.authorization);
            ModelCapabilities capabilities = adapter.capabilities(account, "second-model")
                    .toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertTrue(capabilities.isStreaming());
            adapter.validate(account).toCompletableFuture().get(5, TimeUnit.SECONDS);
        } finally {
            server.stop();
        }
    }

    @Test
    void discoveryKeepsExplicitFalseSeparateFromUnknown() throws Exception {
        ProviderDescriptor provider = new ProviderDescriptor();
        provider.setId("fixture");
        ProviderAccount account = account();
        List<ModelDescriptor> models = ModelFactory.fromArray(
            "{\"data\":[{\"id\":\"known\",\"capabilities\":{"
            + "\"tools\":false,\"vision\":true}}]}", provider, account);
        ModelCapabilities capabilities = models.get(0).getCapabilities();
        assertFalse(capabilities.isTools());
        assertTrue(capabilities.isToolsKnown());
        assertTrue(capabilities.isVision());
        assertTrue(capabilities.isVisionKnown());
        assertFalse(capabilities.isReasoningKnown());
    }

    @Test
    void decodesStreamingDeltasToolCallsUsageAndDone() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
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
            assertEquals("tool_calls", first(listener, InferenceChunk.DONE).getFinishReason());
            assertTrue(listener.complete);
            assertTrue(handler.requestBody.contains("\"stream\":true"));
            assertTrue(handler.requestBody.contains("\"model\":\"test-model\""));
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesNonStreamingResponse() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = NON_STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
                    descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("Complete answer", text(listener, InferenceChunk.DELTA));
            assertEquals("stop", first(listener, InferenceChunk.DONE).getFinishReason());
            assertFalse(handler.requestBody.contains("\"stream\""));
        } finally {
            server.stop();
        }
    }

    @Test
    void serializesToolCallAndMatchingResultForTheNextTurn() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = NON_STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
                descriptor(server.baseUrl()), store());
            InferenceRequest request = request(account(), false);
            RequestMessage assistant = new RequestMessage("assistant", "I will inspect the file.");
            assistant.getToolCalls().add(new ToolCall("call_1", "read_file",
                "{\"path\":\"note.txt\"}"));
            request.getMessages().add(assistant);
            RequestMessage result = new RequestMessage("tool", "file contents");
            result.setToolCallId("call_1");
            result.setToolName("read_file");
            request.getMessages().add(result);
            request.setToolsJson("[{\"type\":\"function\",\"function\":{"
                + "\"name\":\"read_file\",\"description\":\"Read a file\","
                + "\"parameters\":{\"type\":\"object\"}}}]");

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            List<String> messages = Json.elements(Json.object(handler.requestBody).get("messages"));
            Map<String, String> assistantJson = Json.object(messages.get(2));
            Map<String, String> toolCalls = Json.object(Json.elements(
                assistantJson.get("tool_calls")).get(0));
            Map<String, String> function = Json.object(toolCalls.get("function"));
            assertEquals("call_1", toolCalls.get("id"));
            assertEquals("read_file", function.get("name"));
            assertEquals("{\"path\":\"note.txt\"}", function.get("arguments"));
            Map<String, String> toolResult = Json.object(messages.get(3));
            assertEquals("tool", toolResult.get("role"));
            assertEquals("call_1", toolResult.get("tool_call_id"));
            assertEquals("file contents", toolResult.get("content"));
            assertTrue(handler.requestBody.contains("\"tools\":[{\"type\":\"function\""));
        } finally {
            server.stop();
        }
    }

    private static ProviderDescriptor descriptor(String baseUrl) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("openai-test");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath("/v1/models");
        return descriptor;
    }

    private static MemoryCredentialStore store() throws IOException {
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

    private static int count(RecordingListener listener, String type) {
        int total = 0;
        for (int index = 0; index < listener.chunks.size(); index++) {
            if (type.equals(listener.chunks.get(index).getType())) {
                total++;
            }
        }
        return total;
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
