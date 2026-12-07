package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Declarative generic HTTP mapping: real decoding and clear failures. */
class GenericHttpAdapterTest {

    private static final String TEMPLATE =
            "{\"model\":${model},\"messages\":${messages},\"tools\":${tools},"
            + "\"temperature\":${temperature},\"stream\":${stream}}";

    private static final String STREAM =
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hel\"}}]}\n\n"
            + "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"lo\"}}]}\n\n"
            + "data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,"
            + "\"id\":\"call_1\",\"function\":{\"name\":\"lookup\",\"arguments\":\"{\\\"q\\\":\"}}]}}]}\n\n"
            + "data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,"
            + "\"function\":{\"arguments\":\"\\\"x\\\"}\"}}]}}]}\n\n"
            + "data: {\"choices\":[{\"index\":0,\"finish_reason\":\"tool_calls\"}],"
            + "\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":3}}\n\n"
            + "data: [DONE]\n\n";

    @Test
    void decodesSseWithTheConfiguredMapping() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    descriptor(server.baseUrl(), "sse", openAiFields()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("Hello", text(listener, InferenceChunk.DELTA));
            String toolJson = first(listener, InferenceChunk.TOOL_CALL).getToolCallJson();
            assertEquals("lookup", Json.object(toolJson).get("name"));
            assertEquals("{\"q\":\"x\"}", Json.object(toolJson).get("arguments"));
            TokenUsage usage = first(listener, InferenceChunk.USAGE).getUsage();
            assertEquals(5, usage.getPromptTokens());
            assertEquals(3, usage.getCompletionTokens());
            assertEquals("tool_calls", first(listener, InferenceChunk.DONE).getFinishReason());
            assertTrue(handler.requestBody.contains("\"model\":\"test-model\""));
            assertTrue(handler.requestBody.contains("\"stream\":true"));
            assertTrue(handler.requestBody.contains("\"messages\":["));
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesNonStreamingJsonWithTheConfiguredMapping() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{\"choices\":[{\"message\":{\"content\":\"Answer\"}}],"
                + "\"usage\":{\"prompt_tokens\":2,\"completion_tokens\":4}}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            HashMap<String, String> fields = new HashMap<String, String>();
            fields.put("text", "choices.0.message.content");
            fields.put("usagePrompt", "usage.prompt_tokens");
            fields.put("usageCompletion", "usage.completion_tokens");
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    descriptor(server.baseUrl(), "json", fields), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("Answer", text(listener, InferenceChunk.DELTA));
            assertEquals(2, first(listener, InferenceChunk.USAGE).getUsage().getPromptTokens());
        } finally {
            server.stop();
        }
    }

    @Test
    void missingMappingFailsClearly() throws Exception {
        StubHandler handler = new StubHandler();
        TestHttpServer server = new TestHttpServer(handler);
        try {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("generic-test");
            descriptor.setProtocol("generic-http");
            descriptor.setBaseUrl(server.baseUrl());
            descriptor.setMetadataJson("{\"requiresEndpoint\":true}");
            GenericHttpAdapter adapter = new GenericHttpAdapter(descriptor, store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            assertTrue(listener.error.getMessage().contains("requestTemplate"),
                    listener.error.getMessage());
        } finally {
            server.stop();
        }
    }

    @Test
    void wrongMappingFailsClearlyInsteadOfSucceedingSilently() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            HashMap<String, String> fields = new HashMap<String, String>();
            fields.put("textDelta", "never.there");
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    descriptor(server.baseUrl(), "sse", fields), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            assertTrue(listener.error.getMessage().contains("did not match"),
                    listener.error.getMessage());
        } finally {
            server.stop();
        }
    }

    @Test
    void toolCallMappingThatIsNotAnArrayFailsClearly() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "data: {\"choices\":[{\"delta\":{\"tool_calls\":\"oops\"}}]}\n\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            HashMap<String, String> fields = new HashMap<String, String>();
            fields.put("textDelta", "choices.0.delta.content");
            fields.put("toolCall", "choices.0.delta.tool_calls");
            fields.put("toolCallName", "function.name");
            fields.put("toolCallArguments", "function.arguments");
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    descriptor(server.baseUrl(), "sse", fields), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            assertTrue(listener.error.getMessage().contains("did not resolve to an array"),
                    listener.error.getMessage());
        } finally {
            server.stop();
        }
    }

    @Test
    void unsupportedPlaceholderFailsClearly() throws Exception {
        StubHandler handler = new StubHandler();
        TestHttpServer server = new TestHttpServer(handler);
        try {
            HashMap<String, String> fields = new HashMap<String, String>();
            fields.put("textDelta", "choices.0.delta.content");
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    descriptor(server.baseUrl(), "sse", fields, "{\"x\":${unknown}}"), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            assertTrue(listener.error.getMessage().contains("unsupported placeholder"),
                    listener.error.getMessage());
        } finally {
            server.stop();
        }
    }

    @Test
    void httpErrorIsNormalizedAndKeepsTheCredentialPrivate() throws Exception {
        StubHandler handler = new StubHandler();
        handler.status = 429;
        handler.responseBody = "{\"error\":{\"message\":\"slow down sk-test\"}}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    descriptor(server.baseUrl(), "sse", openAiFields()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            String message = listener.error.getMessage();
            assertTrue(message.contains("429"), message);
            assertFalse(message.contains("sk-test"), message);
            assertFalse(message.contains("slow down"), message);
        } finally {
            server.stop();
        }
    }

    @Test
    void streamsOverTheDeclaredWebSocketEndpoint() throws Exception {
        LocalWebSocketServer server = new LocalWebSocketServer(false);
        try {
            HashMap<String, String> fields = new HashMap<String, String>();
            fields.put("textDelta", "choices.0.delta.content");
            fields.put("finish", "choices.0.finish_reason");
            HashMap<String, String> metadata = new HashMap<String, String>();
            metadata.put("requestTemplate", "{\"model\":${model}}");
            metadata.put("responseType", "sse");
            metadata.put("wsPath", "/stream");
            metadata.put("wsTimeoutMillis", "5000");
            metadata.put("fields", Json.stringify(fields));
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("generic-ws-test");
            descriptor.setProtocol("generic-http");
            descriptor.setBaseUrl(server.httpUrl());
            descriptor.setMetadataJson(Json.stringify(metadata));

            GenericHttpAdapter adapter = new GenericHttpAdapter(descriptor, store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("Hi", text(listener, InferenceChunk.DELTA));
            assertEquals("stop", first(listener, InferenceChunk.DONE).getFinishReason());
            assertTrue(server.receivedText(5000).contains("\"model\":\"test-model\""));
        } finally {
            server.close();
        }
    }

    @Test
    void cancellationStopsChunkDelivery() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "data: {\"choices\":[{\"delta\":{\"content\":\"one\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"two\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"three\"}}]}\n\n";
        handler.chunked = true;
        handler.delayMillis = 120;
        handler.initialDelayMillis = 300;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    descriptor(server.baseUrl(), "sse", openAiFields()), store());
            RecordingListener listener = new RecordingListener();
            listener.cancelOnFirstDelta = true;
            HttpInferenceHandle handle = (HttpInferenceHandle) adapter.execute(
                    request(true), listener);
            listener.handle = handle;
            waitUntilDone(handle);
            assertTrue(handle.isCancelled());
            int delivered = listener.chunks.size();
            Thread.sleep(300);
            assertEquals(delivered, listener.chunks.size());
            assertFalse(listener.complete);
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

    private static Map<String, String> openAiFields() {
        HashMap<String, String> fields = new HashMap<String, String>();
        fields.put("text", "choices.0.message.content");
        fields.put("textDelta", "choices.0.delta.content");
        fields.put("toolCall", "choices.0.delta.tool_calls");
        fields.put("toolCallIndex", "index");
        fields.put("toolCallId", "id");
        fields.put("toolCallName", "function.name");
        fields.put("toolCallArguments", "function.arguments");
        fields.put("usagePrompt", "usage.prompt_tokens");
        fields.put("usageCompletion", "usage.completion_tokens");
        fields.put("finish", "choices.0.finish_reason");
        fields.put("error", "error.message");
        fields.put("errorCode", "error.code");
        return fields;
    }

    private static ProviderDescriptor descriptor(String baseUrl, String responseType,
                                                 Map<String, String> fields) {
        return descriptor(baseUrl, responseType, fields, TEMPLATE);
    }

    private static ProviderDescriptor descriptor(String baseUrl, String responseType,
                                                 Map<String, String> fields,
                                                 String template) {
        HashMap<String, String> metadata = new HashMap<String, String>();
        metadata.put("requestTemplate", template);
        metadata.put("responseType", responseType);
        metadata.put("fields", Json.stringify(fields));
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("generic-test");
        descriptor.setProtocol("generic-http");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath("/v1/models");
        descriptor.setMetadataJson(Json.stringify(metadata));
        return descriptor;
    }

    private static MemoryCredentialStore store() throws Exception {
        MemoryCredentialStore store = new MemoryCredentialStore();
        store.store("key-1", "sk-test");
        return store;
    }

    private static InferenceRequest request(boolean streaming) {
        ProviderAccount account = new ProviderAccount();
        account.setCredentialRef("key-1");
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId("test-model");
        request.setStreaming(streaming);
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
