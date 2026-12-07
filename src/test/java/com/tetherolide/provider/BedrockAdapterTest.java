package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Bedrock Converse request shape, SigV4 headers, decoding and normalized errors. */
class BedrockAdapterTest {

    private static final String MODEL = "anthropic.claude-3-5-sonnet-20240620-v1:0";

    private static final String CONVERSE_JSON = "{\"output\":{\"message\":{\"role\":\"assistant\","
            + "\"content\":[{\"text\":\"Hello\"},{\"toolUse\":{\"toolUseId\":\"toolu_1\","
            + "\"name\":\"lookup\",\"input\":{\"q\":\"x\"}}}]}},\"stopReason\":\"tool_use\","
            + "\"usage\":{\"inputTokens\":10,\"outputTokens\":4,\"cacheReadInputTokens\":2,"
            + "\"cacheWriteInputTokens\":1}}";

    private static final String CONVERSE_STREAM =
            "event: messageStart\ndata: {\"messageStart\":{\"role\":\"assistant\"}}\n\n"
            + "event: contentBlockDelta\ndata: {\"contentBlockDelta\":{\"delta\":"
            + "{\"text\":\"Hel\"},\"contentBlockIndex\":0}}\n\n"
            + "event: contentBlockDelta\ndata: {\"contentBlockDelta\":{\"delta\":"
            + "{\"text\":\"lo\"},\"contentBlockIndex\":0}}\n\n"
            + "event: contentBlockStart\ndata: {\"contentBlockStart\":{\"start\":"
            + "{\"toolUse\":{\"toolUseId\":\"toolu_1\",\"name\":\"lookup\"}},"
            + "\"contentBlockIndex\":1}}\n\n"
            + "event: contentBlockDelta\ndata: {\"contentBlockDelta\":{\"delta\":"
            + "{\"toolUse\":{\"input\":\"{\\\"q\\\":\"}},\"contentBlockIndex\":1}}\n\n"
            + "event: contentBlockDelta\ndata: {\"contentBlockDelta\":{\"delta\":"
            + "{\"toolUse\":{\"input\":\"\\\"x\\\"}\"}},\"contentBlockIndex\":1}}\n\n"
            + "event: messageStop\ndata: {\"messageStop\":{\"stopReason\":\"tool_use\"}}\n\n"
            + "event: metadata\ndata: {\"metadata\":{\"usage\":{\"inputTokens\":10,"
            + "\"outputTokens\":4,\"cacheReadInputTokens\":2,\"cacheWriteInputTokens\":1}}}\n\n";

    @Test
    void signsEveryRequestWithSigV4Headers() throws Exception {
        BedrockHandler handler = new BedrockHandler();
        handler.responseBody = CONVERSE_JSON;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            BedrockAdapter adapter = new BedrockAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(server.baseUrl()), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertTrue(handler.authorization.startsWith(
                    "AWS4-HMAC-SHA256 Credential=AKIDTESTONLY/"), handler.authorization);
            assertTrue(handler.authorization.contains("/us-east-1/bedrock/aws4_request"),
                    handler.authorization);
            assertTrue(handler.authorization.contains("SignedHeaders="), handler.authorization);
            assertTrue(handler.authorization.contains("x-amz-date"), handler.authorization);
            assertTrue(handler.amzDate.matches("\\d{8}T\\d{6}Z"), handler.amzDate);
            assertTrue(handler.contentSha.matches("[0-9a-f]{64}"), handler.contentSha);
            assertEquals("session-token", handler.securityToken);
            assertEquals("/model/" + MODEL + "/converse", handler.path);
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesConverseResponseWithUsageAndToolUse() throws Exception {
        BedrockHandler handler = new BedrockHandler();
        handler.responseBody = CONVERSE_JSON;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            BedrockAdapter adapter = new BedrockAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(server.baseUrl()), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("Hello", text(listener, InferenceChunk.DELTA));
            String toolJson = first(listener, InferenceChunk.TOOL_CALL).getToolCallJson();
            assertEquals("lookup", Json.object(toolJson).get("name"));
            assertEquals("{\"q\":\"x\"}", Json.object(toolJson).get("arguments"));
            TokenUsage usage = first(listener, InferenceChunk.USAGE).getUsage();
            assertEquals(10, usage.getPromptTokens());
            assertEquals(4, usage.getCompletionTokens());
            assertEquals(2, usage.getCachedTokens());
            assertEquals(1, usage.getCacheCreationTokens());
            assertEquals("tool_calls", first(listener, InferenceChunk.DONE).getFinishReason());
            assertTrue(listener.complete);
        } finally {
            server.stop();
        }
    }

    @Test
    void decodesConverseStreamEvents() throws Exception {
        BedrockHandler handler = new BedrockHandler();
        handler.responseBody = CONVERSE_STREAM;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            BedrockAdapter adapter = new BedrockAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(server.baseUrl()), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertEquals("Hello", text(listener, InferenceChunk.DELTA));
            String toolJson = first(listener, InferenceChunk.TOOL_CALL).getToolCallJson();
            assertEquals("lookup", Json.object(toolJson).get("name"));
            assertEquals("{\"q\":\"x\"}", Json.object(toolJson).get("arguments"));
            TokenUsage usage = first(listener, InferenceChunk.USAGE).getUsage();
            assertEquals(10, usage.getPromptTokens());
            assertEquals(4, usage.getCompletionTokens());
            assertEquals("tool_calls", first(listener, InferenceChunk.DONE).getFinishReason());
            assertEquals("/model/" + MODEL + "/converse-stream", handler.path);
            assertTrue(listener.complete);
        } finally {
            server.stop();
        }
    }

    @Test
    void serializesMessagesSystemInferenceConfigAndTools() throws Exception {
        BedrockHandler handler = new BedrockHandler();
        handler.responseBody = "{\"output\":{\"message\":{\"content\":[]}},"
                + "\"stopReason\":\"end_turn\"}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            BedrockAdapter adapter = new BedrockAdapter(descriptor(server.baseUrl()), store());
            InferenceRequest request = request(account(server.baseUrl()), false);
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
                    + "\"parameters\":{\"type\":\"object\",\"properties\":{\"path\":"
                    + "{\"type\":\"string\"}},\"required\":[\"path\"]}}}]");
            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertTrue(listener.error == null, "execute failed: " + listener.error);
            String body = handler.requestBody;
            assertTrue(body.contains("\"system\":[{\"text\":\"Be brief\"}]"), body);
            assertTrue(body.contains("\"inferenceConfig\""), body);
            assertTrue(body.contains("\"maxTokens\":64"), body);
            assertTrue(body.contains("\"toolConfig\""), body);
            assertTrue(body.contains("\"toolSpec\""), body);
            assertTrue(body.contains("\"toolResult\""), body);
            assertTrue(body.contains("\"toolUseId\":\"call_1\""), body);
            assertTrue(body.contains("\"role\":\"assistant\""), body);
        } finally {
            server.stop();
        }
    }

    @Test
    void httpErrorIsNormalizedAndDoesNotEchoTheCredential() throws Exception {
        BedrockHandler handler = new BedrockHandler();
        handler.status = 403;
        handler.responseBody = "{\"message\":\"denied for test-secret-value\"}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            BedrockAdapter adapter = new BedrockAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(server.baseUrl()), false), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            assertTrue(listener.error instanceof ProviderFailure);
            ProviderFailure failure = (ProviderFailure) listener.error;
            assertEquals(ProviderErrorKind.AUTH, failure.getKind());
            assertEquals(403, failure.getStatus());
            assertFalse(failure.getMessage().contains("test-secret-value"));
            assertFalse(failure.getMessage().contains("denied"));
        } finally {
            server.stop();
        }
    }

    @Test
    void streamErrorIsNormalizedWithoutEchoingTheMessage() throws Exception {
        BedrockHandler handler = new BedrockHandler();
        handler.responseBody = "event: throttlingException\ndata: {\"throttlingException\":"
                + "{\"message\":\"slow down test-secret-value\"}}\n\n";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            BedrockAdapter adapter = new BedrockAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(server.baseUrl()), true), listener);
            assertTrue(listener.finished.await(5, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            assertTrue(listener.error instanceof ProviderFailure);
            ProviderFailure failure = (ProviderFailure) listener.error;
            assertEquals(ProviderErrorKind.RATE_LIMIT, failure.getKind());
            assertFalse(failure.getMessage().contains("test-secret-value"));
            assertFalse(failure.getMessage().contains("slow down"));
        } finally {
            server.stop();
        }
    }

    private static ProviderDescriptor descriptor(String baseUrl) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("bedrock-test");
        descriptor.setProtocol("bedrock");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setAuthType("aws-sigv4");
        descriptor.setMetadataJson("{\"signing\":\"aws-sigv4\",\"region\":\"us-east-1\","
                + "\"service\":\"bedrock\",\"accessKeyRef\":\"aws-access\","
                + "\"secretKeyRef\":\"aws-secret\",\"sessionTokenRef\":\"aws-session\"}");
        return descriptor;
    }

    private static MemoryCredentialStore store() throws Exception {
        MemoryCredentialStore store = new MemoryCredentialStore();
        store.store("aws-access", "AKIDTESTONLY");
        store.store("aws-secret", "test-secret-value");
        store.store("aws-session", "session-token");
        return store;
    }

    private static ProviderAccount account(String endpoint) {
        ProviderAccount account = new ProviderAccount();
        account.setCredentialRef("aws-access");
        account.setEndpoint(endpoint);
        return account;
    }

    private static InferenceRequest request(ProviderAccount account, boolean streaming) {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId(MODEL);
        request.setStreaming(streaming);
        request.setSystemInstruction("Be brief");
        request.setTemperature(0.2);
        request.setMaxTokens(64);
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

    /** Records the SigV4 headers and request body, then replays one canned payload. */
    private static final class BedrockHandler implements HttpHandler {

        volatile String responseBody = "";
        volatile int status = 200;
        volatile String authorization = "";
        volatile String amzDate = "";
        volatile String contentSha = "";
        volatile String securityToken = "";
        volatile String requestBody = "";
        volatile String path = "";

        public void handle(HttpExchange exchange) throws IOException {
            path = exchange.getRequestURI().getPath();
            authorization = header(exchange, "Authorization");
            amzDate = header(exchange, "x-amz-date");
            contentSha = header(exchange, "x-amz-content-sha256");
            securityToken = header(exchange, "x-amz-security-token");
            requestBody = read(exchange);
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            OutputStream output = exchange.getResponseBody();
            try {
                output.write(bytes);
            } finally {
                output.close();
            }
            exchange.close();
        }

        private String read(HttpExchange exchange) throws IOException {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            while (true) {
                int count = exchange.getRequestBody().read(chunk);
                if (count < 0) {
                    break;
                }
                buffer.write(chunk, 0, count);
            }
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        }

        private String header(HttpExchange exchange, String name) {
            List<String> values = exchange.getRequestHeaders().get(name);
            if (values == null || values.size() == 0) {
                return "";
            }
            return values.get(0);
        }
    }
}
