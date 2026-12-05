package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import java.util.Map;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class OllamaAdapterTest {

    private static final String MODELS = "{\"models\":[{\"name\":\"llama3:latest\","
            + "\"details\":{\"family\":\"llama\"}}]}";

    private static final String NDJSON =
            "{\"model\":\"llama3:latest\",\"message\":{\"role\":\"assistant\","
            + "\"content\":\"Hi\"},\"done\":false}\n"
            + "{\"model\":\"llama3:latest\",\"message\":{\"role\":\"assistant\","
            + "\"content\":\" there\",\"tool_calls\":[{\"function\":{\"name\":\"lookup\","
            + "\"arguments\":{\"q\":\"x\"}}}]},\"done\":false}\n"
            + "{\"model\":\"llama3:latest\",\"done_reason\":\"stop\",\"done\":true,"
            + "\"prompt_eval_count\":10,\"eval_count\":4}\n";

    @Test
    void discoversLocalModels() throws Exception {
        StubHandler handler = new StubHandler();
        handler.modelsJson = MODELS;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OllamaAdapter adapter = new OllamaAdapter(descriptor(server.baseUrl()),
                    new MemoryCredentialStore());
            List<com.tetherolide.domain.ModelDescriptor> models = adapter.discoverModels(account())
                    .toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(1, models.size());
            assertEquals("llama3:latest", models.get(0).getId());
            assertTrue(models.get(0).getMetadataJson().contains("details"));
            adapter.validate(account()).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals("", handler.authorization);
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesNdjsonDeltasAndFinalUsage() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = NDJSON;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OllamaAdapter adapter = new OllamaAdapter(descriptor(server.baseUrl()),
                    new MemoryCredentialStore());
            RecordingListener listener = new RecordingListener();
            InferenceHandle handle = adapter.execute(request(account()), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertTrue(handle.isDone());
            assertEquals("Hi there", text(listener, InferenceChunk.DELTA));
            String toolJson = first(listener, InferenceChunk.TOOL_CALL).getToolCallJson();
            assertEquals("lookup", Json.object(toolJson).get("name"));
            assertEquals("{\"q\":\"x\"}", Json.object(toolJson).get("arguments"));
            TokenUsage usage = first(listener, InferenceChunk.USAGE).getUsage();
            assertEquals(10, usage.getPromptTokens());
            assertEquals(4, usage.getCompletionTokens());
            assertEquals("stop", first(listener, InferenceChunk.DONE).getFinishReason());
            assertTrue(listener.complete);
            assertTrue(handler.requestBody.contains("\"stream\":true"));
            assertTrue(handler.requestBody.contains("\"system\":\"Be brief\""));
        } finally {
            server.stop();
        }
    }

    @Test
    void serializesToolCallsAndMatchingResultForTheNextTurn() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = NDJSON;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OllamaAdapter adapter = new OllamaAdapter(descriptor(server.baseUrl()),
                new MemoryCredentialStore());
            InferenceRequest request = request(account());
            RequestMessage assistant = new RequestMessage("assistant", "Inspecting the note.");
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
            Map<String, String> assistantJson = Json.object(messages.get(1));
            Map<String, String> toolCall = Json.object(Json.elements(
                assistantJson.get("tool_calls")).get(0));
            Map<String, String> function = Json.object(toolCall.get("function"));
            assertEquals("read_file", function.get("name"));
            assertEquals("{\"path\":\"note.txt\"}", function.get("arguments"));
            Map<String, String> toolResult = Json.object(messages.get(2));
            assertEquals("tool", toolResult.get("role"));
            assertEquals("read_file", toolResult.get("name"));
            assertEquals("file contents", toolResult.get("content"));
            assertTrue(handler.requestBody.contains("\"tools\":[{\"type\":\"function\""));
        } finally {
            server.stop();
        }
    }

    private static ProviderDescriptor descriptor(String baseUrl) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("ollama-test");
        descriptor.setProtocol("ollama");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath("/api/tags");
        return descriptor;
    }

    private static ProviderAccount account() {
        return new ProviderAccount();
    }

    private static InferenceRequest request(ProviderAccount account) {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId("llama3:latest");
        request.setStreaming(true);
        request.setSystemInstruction("Be brief");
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
