package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.InferenceLifecycle;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.StructuredPart;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * Every adapter that receives structured JSON emits STRUCTURED_DELTA, plain text
 * never does, and provider payloads stay bounded.
 */
class StructuredDeltaAdaptersTest {

    private static final String SSE_DONE = "data: [DONE]\n\n";

    @Test
    void openAiStreamEmitsStructuredForJsonTextAndToolArguments() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody =
                "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"{\\\"a\\\":\"}}]}\n\n"
                + "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"1}\"}}]}\n\n"
                + "data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,"
                + "\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"f\","
                + "\"arguments\":\"{\\\"q\\\":1}\"},\"x_extra\":\"kept\"}]}}]}\n\n"
                + SSE_DONE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
                    descriptor(server.baseUrl(), "openai-compatible", "/v1/models"), store());
            RecordingListener listener = new RecordingListener();
            HttpInferenceHandle handle = (HttpInferenceHandle) adapter.execute(
                    request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("{\"a\":1}",
                    structuredText(listener, StructuredOutput.TEXT_SCHEMA));
            assertEquals("{\"q\":1}",
                    structuredText(listener, StructuredOutput.TOOL_ARGUMENTS_SCHEMA));
            InferenceChunk toolChunk = firstStructured(listener,
                    StructuredOutput.TOOL_ARGUMENTS_SCHEMA);
            assertTrue(toolChunk.getProviderJson().contains("x_extra"));
            assertEquals(StructuredOutput.SCHEMA_VERSION, toolChunk.getMetadataSchemaVersion());
            assertEquals(InferenceLifecycle.COMPLETED, handle.lifecycle());
        } finally {
            server.stop();
        }
    }

    @Test
    void openAiPlainTextEmitsNoStructuredDelta() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "data: {\"choices\":[{\"index\":0,"
                + "\"delta\":{\"content\":\"Hello\"}}]}\n\n" + SSE_DONE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
                    descriptor(server.baseUrl(), "openai-compatible", "/v1/models"), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals(0, count(listener, InferenceChunk.STRUCTURED_DELTA));
        } finally {
            server.stop();
        }
    }

    @Test
    void openAiFailureReportsFailedLifecycle() throws Exception {
        StubHandler handler = new StubHandler();
        handler.status = 500;
        handler.responseBody = "{\"error\":{\"message\":\"boom\"}}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
                    descriptor(server.baseUrl(), "openai-compatible", "/v1/models"), store());
            RecordingListener listener = new RecordingListener();
            HttpInferenceHandle handle = (HttpInferenceHandle) adapter.execute(
                    request(account(), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals(InferenceLifecycle.FAILED, handle.lifecycle());
            assertFalse(handle.lifecycleReason().contains("boom"));
        } finally {
            server.stop();
        }
    }

    @Test
    void responsesStreamFeedsToolArgumentsAsStructured() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody =
                "event: response.function_call_arguments.delta\ndata: "
                + "{\"type\":\"response.function_call_arguments.delta\",\"item_id\":\"fc_1\","
                + "\"output_index\":0,\"delta\":\"{\\\"city\\\":\"}\n\n"
                + "event: response.function_call_arguments.delta\ndata: "
                + "{\"type\":\"response.function_call_arguments.delta\",\"item_id\":\"fc_1\","
                + "\"output_index\":0,\"delta\":\"\\\"Paris\\\"}\"}\n\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor(server.baseUrl(), "openai-responses", "/v1/models"), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("{\"city\":\"Paris\"}",
                    structuredText(listener, StructuredOutput.TOOL_ARGUMENTS_SCHEMA));
        } finally {
            server.stop();
        }
    }

    @Test
    void responsesPlainTextEmitsNoStructuredDelta() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "event: response.output_text.delta\ndata: "
                + "{\"type\":\"response.output_text.delta\",\"delta\":\"Hello\"}\n\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor(server.baseUrl(), "openai-responses", "/v1/models"), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals(0, count(listener, InferenceChunk.STRUCTURED_DELTA));
        } finally {
            server.stop();
        }
    }

    @Test
    void geminiEmitsStructuredForJsonTextAndFunctionArgs() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "data: {\"candidates\":[{\"content\":{\"parts\":["
                + "{\"text\":\"{\\\"a\\\":1}\"},"
                + "{\"functionCall\":{\"name\":\"f\",\"args\":{\"q\":\"x\"},"
                + "\"x_extra\":\"kept\"}}]},\"finishReason\":\"STOP\"}]}\n\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(
                    descriptor(server.baseUrl(), "gemini", "/v1beta/models"), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("{\"a\":1}", structuredText(listener, StructuredOutput.TEXT_SCHEMA));
            assertEquals("{\"q\":\"x\"}",
                    structuredText(listener, StructuredOutput.TOOL_ARGUMENTS_SCHEMA));
            assertTrue(firstStructured(listener, StructuredOutput.TOOL_ARGUMENTS_SCHEMA)
                    .getProviderJson().contains("x_extra"));
        } finally {
            server.stop();
        }
    }

    @Test
    void geminiPlainTextEmitsNoStructuredDelta() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "data: {\"candidates\":[{\"content\":{\"parts\":["
                + "{\"text\":\"Hello\"}]}}]}\n\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(
                    descriptor(server.baseUrl(), "gemini", "/v1beta/models"), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals(0, count(listener, InferenceChunk.STRUCTURED_DELTA));
        } finally {
            server.stop();
        }
    }

    @Test
    void anthropicFeedsInputJsonFragmentsAsStructured() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody =
                "event: content_block_delta\ndata: {\"type\":\"content_block_delta\","
                + "\"index\":1,\"delta\":{\"type\":\"input_json_delta\","
                + "\"partial_json\":\"{\\\"q\\\":\"}}\n\n"
                + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\","
                + "\"index\":1,\"delta\":{\"type\":\"input_json_delta\","
                + "\"partial_json\":\"\\\"x\\\"}\"}}\n\n"
                + "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            AnthropicAdapter adapter = new AnthropicAdapter(
                    descriptor(server.baseUrl(), "anthropic", "/v1/models"), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("{\"q\":\"x\"}",
                    structuredText(listener, StructuredOutput.TOOL_ARGUMENTS_SCHEMA));
        } finally {
            server.stop();
        }
    }

    @Test
    void anthropicPlainTextEmitsNoStructuredDelta() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody =
                "event: content_block_delta\ndata: {\"type\":\"content_block_delta\","
                + "\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello\"}}\n\n"
                + "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            AnthropicAdapter adapter = new AnthropicAdapter(
                    descriptor(server.baseUrl(), "anthropic", "/v1/models"), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals(0, count(listener, InferenceChunk.STRUCTURED_DELTA));
        } finally {
            server.stop();
        }
    }

    @Test
    void ollamaEmitsStructuredForJsonContentAndToolArguments() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{\"message\":{\"role\":\"assistant\","
                + "\"content\":\"{\\\"a\\\":1}\",\"tool_calls\":[{\"function\":"
                + "{\"name\":\"f\",\"arguments\":{\"q\":\"x\"}}}]},\"done\":false}\n"
                + "{\"done\":true,\"done_reason\":\"stop\"}\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OllamaAdapter adapter = new OllamaAdapter(
                    descriptor(server.baseUrl(), "ollama", "/api/tags"), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("{\"a\":1}", structuredText(listener, StructuredOutput.TEXT_SCHEMA));
            assertEquals("{\"q\":\"x\"}",
                    structuredText(listener, StructuredOutput.TOOL_ARGUMENTS_SCHEMA));
        } finally {
            server.stop();
        }
    }

    @Test
    void ollamaPlainTextEmitsNoStructuredDelta() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{\"message\":{\"role\":\"assistant\",\"content\":\"Hi\"},"
                + "\"done\":true,\"done_reason\":\"stop\"}\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OllamaAdapter adapter = new OllamaAdapter(
                    descriptor(server.baseUrl(), "ollama", "/api/tags"), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals(0, count(listener, InferenceChunk.STRUCTURED_DELTA));
        } finally {
            server.stop();
        }
    }

    @Test
    void genericMappedStructuredFieldPreservesUnknownPayload() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{\"text\":\"Answer\",\"payload\":{\"answer\":42},"
                + "\"extra\":\"kept\"}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            HashMap<String, String> fields = new HashMap<String, String>();
            fields.put("text", "text");
            fields.put("structured", "payload");
            fields.put("structuredSchema", "order.v1");
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    genericDescriptor(server.baseUrl(), fields), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            InferenceChunk structured = firstStructured(listener, "order.v1");
            assertEquals("{\"answer\":42}", structured.getStructuredJson());
            assertTrue(structured.getProviderJson().contains("extra"));
        } finally {
            server.stop();
        }
    }

    @Test
    void genericPlainTextEmitsNoStructuredDelta() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{\"text\":\"Answer\"}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            HashMap<String, String> fields = new HashMap<String, String>();
            fields.put("text", "text");
            GenericHttpAdapter adapter = new GenericHttpAdapter(
                    genericDescriptor(server.baseUrl(), fields), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals(0, count(listener, InferenceChunk.STRUCTURED_DELTA));
        } finally {
            server.stop();
        }
    }

    @Test
    void unknownProviderFieldsStayBounded() {
        HashMap<String, String> source = new HashMap<String, String>();
        StringBuilder big = new StringBuilder();
        for (int index = 0; index < StructuredPart.MAX_PROVIDER_CHARS + 50; index++) {
            big.append('x');
        }
        source.put("extra", big.toString());
        String json = StructuredOutput.unknownFields(source, new String[] {"known"});
        assertTrue(json.length() <= StructuredPart.MAX_PROVIDER_CHARS);
        assertTrue(json.contains("extra"));
    }

    @Test
    void plainTextNeverOpensAStructuredStream() {
        assertFalse(StructuredOutput.opensJson("Hello"));
        assertFalse(StructuredOutput.opensJson("   "));
        assertTrue(StructuredOutput.opensJson("  {\"a\":1}"));
        assertTrue(StructuredOutput.opensJson("[1,2]"));
    }

    private static String structuredText(RecordingListener listener, String schemaId) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < listener.chunks.size(); index++) {
            InferenceChunk chunk = listener.chunks.get(index);
            if (InferenceChunk.STRUCTURED_DELTA.equals(chunk.getType())
                    && schemaId.equals(chunk.getSchemaId())) {
                result.append(chunk.getStructuredJson());
            }
        }
        return result.toString();
    }

    private static InferenceChunk firstStructured(RecordingListener listener, String schemaId) {
        for (int index = 0; index < listener.chunks.size(); index++) {
            InferenceChunk chunk = listener.chunks.get(index);
            if (InferenceChunk.STRUCTURED_DELTA.equals(chunk.getType())
                    && schemaId.equals(chunk.getSchemaId())) {
                return chunk;
            }
        }
        throw new AssertionError("Missing structured chunk: " + schemaId);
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

    private static ProviderDescriptor descriptor(String baseUrl, String protocol,
            String modelsPath) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("structured-test");
        descriptor.setProtocol(protocol);
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath(modelsPath);
        return descriptor;
    }

    private static ProviderDescriptor genericDescriptor(String baseUrl,
            Map<String, String> fields) {
        ProviderDescriptor descriptor = descriptor(baseUrl, "generic-http", "/v1/models");
        StringBuilder metadata = new StringBuilder();
        metadata.append("{\"chatPath\":\"/chat\",");
        metadata.append("\"requestTemplate\":\"{\\\"model\\\":${model}}\",");
        metadata.append("\"responseType\":\"json\",\"fields\":{");
        boolean first = true;
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            if (!first) {
                metadata.append(',');
            }
            first = false;
            metadata.append(Json.quote(entry.getKey()));
            metadata.append(':');
            metadata.append(Json.quote(entry.getValue()));
        }
        metadata.append("}}");
        descriptor.setMetadataJson(metadata.toString());
        return descriptor;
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
}
