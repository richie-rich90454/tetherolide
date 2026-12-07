package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Requests are serialized per protocol, bounded, and omitted when nothing was asked. */
class ResponseFormatRequestTest {

    private static final String OBJECT_SCHEMA =
            "{\"type\":\"object\",\"properties\":{\"answer\":{\"type\":\"string\"}}}";

    @Test
    void defaultRequestAsksForNothing() {
        InferenceRequest request = new InferenceRequest();
        assertEquals(InferenceRequest.ResponseFormat.NONE, request.getResponseFormat());
        assertEquals("", request.getResponseSchemaId());
        assertEquals("", request.getResponseSchemaJson());
        assertTrue(!request.hasStructuredOutput());
        assertEquals("", request.structuredInstruction());
    }

    @Test
    void schemaMustBeAJsonObject() {
        InferenceRequest request = new InferenceRequest();
        try {
            request.setResponseSchemaJson("[1,2]");
            fail("An array must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("JSON object"));
        }
        try {
            request.setResponseSchemaJson("not json");
            fail("Malformed text must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("JSON object"));
        }
        request.setResponseSchemaJson(OBJECT_SCHEMA);
        assertEquals(OBJECT_SCHEMA, request.getResponseSchemaJson());
    }

    @Test
    void schemaIsBoundedTo32KiB() {
        StringBuilder schema = new StringBuilder("{\"type\":\"object\",\"description\":\"");
        while (schema.length() < InferenceRequest.MAX_RESPONSE_SCHEMA_CHARS - 2) {
            schema.append('x');
        }
        schema.append("\"}");
        assertEquals(InferenceRequest.MAX_RESPONSE_SCHEMA_CHARS, schema.length());
        InferenceRequest request = new InferenceRequest();
        request.setResponseSchemaJson(schema.toString());

        schema.append(' ');
        try {
            request.setResponseSchemaJson(schema.toString());
            fail("An oversized schema must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("bound"));
        }
    }

    @Test
    void schemaIdIsBounded() {
        StringBuilder id = new StringBuilder();
        while (id.length() <= InferenceRequest.MAX_RESPONSE_SCHEMA_ID_CHARS) {
            id.append('a');
        }
        InferenceRequest request = new InferenceRequest();
        try {
            request.setResponseSchemaId(id.toString());
            fail("An oversized schema id must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("schema id"));
        }
        request.setResponseSchemaId("order");
        assertEquals("order", request.responseSchemaName());
    }

    @Test
    void openAiCompatibleSerializesObjectAndSchema() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
                    descriptor(server.baseUrl(), "openai-compatible"), store());
            InferenceRequest object = request(account());
            object.setResponseFormat(InferenceRequest.ResponseFormat.JSON_OBJECT);
            execute(adapter, object);
            assertEquals("json_object",
                    Json.object(Json.object(handler.requestBody).get("response_format"))
                            .get("type"));

            InferenceRequest schema = request(account());
            schema.requestJsonSchema("order", OBJECT_SCHEMA);
            execute(adapter, schema);
            Map<String, String> format = Json.object(
                    Json.object(handler.requestBody).get("response_format"));
            assertEquals("json_schema", format.get("type"));
            Map<String, String> named = Json.object(format.get("json_schema"));
            assertEquals("order", named.get("name"));
            assertEquals(OBJECT_SCHEMA, named.get("schema"));
        } finally {
            server.stop();
        }
    }

    @Test
    void openAiCompatibleOmitsFormatWhenNone() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiCompatibleAdapter adapter = new OpenAiCompatibleAdapter(
                    descriptor(server.baseUrl(), "openai-compatible"), store());
            execute(adapter, request(account()));
            assertNull(Json.object(handler.requestBody).get("response_format"));
        } finally {
            server.stop();
        }
    }

    @Test
    void responsesSerializesTextFormat() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OpenAiResponsesAdapter adapter = new OpenAiResponsesAdapter(
                    descriptor(server.baseUrl(), "openai-responses"), store());
            InferenceRequest schema = request(account());
            schema.requestJsonSchema("order", OBJECT_SCHEMA);
            execute(adapter, schema);
            Map<String, String> format = Json.object(
                    Json.object(Json.object(handler.requestBody).get("text")).get("format"));
            assertEquals("json_schema", format.get("type"));
            assertEquals("order", format.get("name"));
            assertEquals(OBJECT_SCHEMA, format.get("schema"));
        } finally {
            server.stop();
        }
    }

    @Test
    void geminiSerializesMimeTypeAndSanitizedSchema() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            GeminiAdapter adapter = new GeminiAdapter(
                    descriptor(server.baseUrl(), "gemini"), store());
            InferenceRequest schema = request(account());
            schema.requestJsonSchema("order", "{\"type\":\"object\",\"title\":\"Order\","
                    + "\"additionalProperties\":false,\"properties\":{\"id\":"
                    + "{\"type\":\"string\"}}}");
            execute(adapter, schema);
            Map<String, String> config = Json.object(
                    Json.object(handler.requestBody).get("generationConfig"));
            assertEquals("application/json", config.get("responseMimeType"));
            String responseSchema = config.get("responseSchema");
            assertTrue(responseSchema.contains("\"properties\""), responseSchema);
            assertTrue(!responseSchema.contains("additionalProperties"), responseSchema);
            assertTrue(!responseSchema.contains("\"title\""), responseSchema);
        } finally {
            server.stop();
        }
    }

    @Test
    void anthropicUsesAPromptLevelInstruction() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            AnthropicAdapter adapter = new AnthropicAdapter(
                    descriptor(server.baseUrl(), "anthropic"), store());
            InferenceRequest schema = request(account());
            schema.requestJsonSchema("order", OBJECT_SCHEMA);
            execute(adapter, schema);
            Map<String, String> root = Json.object(handler.requestBody);
            assertNull(root.get("response_format"));
            String system = root.get("system");
            assertTrue(system.contains("Respond with a single JSON"), system);
            assertTrue(system.contains("prompt-level request"), system);
            assertTrue(system.contains("order"), system);
        } finally {
            server.stop();
        }
    }

    @Test
    void ollamaSerializesFormatStringAndSchema() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            OllamaAdapter adapter = new OllamaAdapter(
                    descriptor(server.baseUrl(), "ollama"), store());
            InferenceRequest object = request(account());
            object.setResponseFormat(InferenceRequest.ResponseFormat.JSON_OBJECT);
            execute(adapter, object);
            assertEquals("json", Json.object(handler.requestBody).get("format"));

            InferenceRequest schema = request(account());
            schema.requestJsonSchema("order", OBJECT_SCHEMA);
            execute(adapter, schema);
            assertEquals(OBJECT_SCHEMA, Json.object(handler.requestBody).get("format"));
        } finally {
            server.stop();
        }
    }

    @Test
    void genericUsesTheDeclarativePlaceholder() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{\"text\":\"Answer\"}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            ProviderDescriptor descriptor = descriptor(server.baseUrl(), "generic-http");
            descriptor.setMetadataJson("{\"chatPath\":\"/chat\","
                    + "\"requestTemplate\":\"{\\\"model\\\":${model},"
                    + "\\\"response_format\\\":${responseFormat}}\","
                    + "\"responseType\":\"json\",\"fields\":{\"text\":\"text\"}}");
            GenericHttpAdapter adapter = new GenericHttpAdapter(descriptor, store());
            InferenceRequest object = request(account());
            object.setResponseFormat(InferenceRequest.ResponseFormat.JSON_OBJECT);
            execute(adapter, object);
            assertEquals("json_object",
                    Json.object(Json.object(handler.requestBody).get("response_format"))
                            .get("type"));
        } finally {
            server.stop();
        }
    }

    @Test
    void bedrockUsesAPromptLevelInstruction() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = "{}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            ProviderDescriptor descriptor = descriptor(server.baseUrl(), "bedrock");
            descriptor.setAuthType("aws-sigv4");
            descriptor.setMetadataJson("{\"signing\":\"aws-sigv4\",\"region\":\"us-east-1\","
                    + "\"service\":\"bedrock\",\"accessKeyRef\":\"aws-access\","
                    + "\"secretKeyRef\":\"aws-secret\",\"sessionTokenRef\":\"aws-session\"}");
            MemoryCredentialStore store = new MemoryCredentialStore();
            store.store("aws-access", "AKIDTESTONLY");
            store.store("aws-secret", "test-secret-value");
            store.store("aws-session", "session-token");
            BedrockAdapter adapter = new BedrockAdapter(descriptor, store);
            ProviderAccount account = account();
            account.setCredentialRef("aws-access");
            account.setEndpoint(server.baseUrl());
            InferenceRequest schema = request(account);
            schema.setModelId("anthropic.claude-3-5-sonnet-20240620-v1:0");
            schema.requestJsonSchema("order", OBJECT_SCHEMA);
            execute(adapter, schema);
            Map<String, String> root = Json.object(handler.requestBody);
            String system = Json.elements(root.get("system")).get(0);
            String text = Json.object(system).get("text");
            assertTrue(text.contains("Respond with a single JSON"), text);
            assertTrue(text.contains("prompt-level request"), text);
            assertNull(root.get("response_format"));
        } finally {
            server.stop();
        }
    }

    private static void execute(ProviderAdapter adapter, InferenceRequest request)
            throws InterruptedException {
        RecordingListener listener = new RecordingListener();
        adapter.execute(request, listener);
        if (!listener.finished.await(5, TimeUnit.SECONDS)) {
            throw new AssertionError("The adapter did not finish");
        }
        if (listener.error != null) {
            throw new AssertionError("The adapter failed: " + listener.error);
        }
    }

    private static ProviderDescriptor descriptor(String baseUrl, String protocol) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("response-format-test");
        descriptor.setProtocol(protocol);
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

    private static InferenceRequest request(ProviderAccount account) {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId("test-model");
        request.setTemperature(0.2);
        request.getMessages().add(new RequestMessage("user", "Hello"));
        return request;
    }
}
