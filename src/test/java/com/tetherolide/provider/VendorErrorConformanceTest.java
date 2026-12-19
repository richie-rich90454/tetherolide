package com.tetherolide.provider;

import static com.tetherolide.provider.VendorConformanceSupport.SECRET;

import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Vendor error-format conformance: canned, documented-shape responses for each
 * adapter family are replayed through the real adapters on a local fixture
 * server. No vendor endpoint is contacted.
 */
class VendorErrorConformanceTest {

    private VendorProbeHandler handler;
    private TestHttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        handler = new VendorProbeHandler();
        server = new TestHttpServer(handler);
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    // OpenAI-compatible envelope: {"error":{"message","type","param","code"}}.
    @Test
    void openAiCompatibleStatusErrors() throws Exception {
        expect(openAi(), false, 401,
                openAiError("invalid_request_error", "invalid_api_key",
                        "Incorrect API key provided: " + SECRET),
                ProviderErrorKind.AUTH, SECRET, "Incorrect API key");
        expect(openAi(), false, 429,
                openAiError("insufficient_quota", "insufficient_quota",
                        "You exceeded your current quota: " + SECRET),
                ProviderErrorKind.RATE_LIMIT, SECRET, "exceeded your current quota");
        expect(openAi(), false, 500,
                openAiError("server_error", null, "The server had an error: " + SECRET),
                ProviderErrorKind.UNAVAILABLE, SECRET, "server had an error");
    }

    @Test
    void openAiCompatibleStreamErrorEventUsesTheProviderCode() throws Exception {
        expect(openAi(), true, 200,
                sse(openAiError("tokens", "rate_limit_exceeded",
                        "Rate limit reached: " + SECRET)),
                ProviderErrorKind.RATE_LIMIT, SECRET, "Rate limit reached");
        expect(openAi(), true, 200,
                sse(openAiError("invalid_request_error", "invalid_api_key",
                        "Incorrect API key: " + SECRET)),
                ProviderErrorKind.AUTH, SECRET, "Incorrect API key");
    }

    // Anthropic envelope: {"type":"error","error":{"type","message"}}.
    @Test
    void anthropicStatusErrorsIncludeOverloaded529() throws Exception {
        expect(anthropic(), false, 529,
                anthropicError("overloaded_error", "Overloaded: " + SECRET),
                ProviderErrorKind.UNAVAILABLE, SECRET, "Overloaded");
        expect(anthropic(), false, 429,
                anthropicError("rate_limit_error", "Rate limited: " + SECRET),
                ProviderErrorKind.RATE_LIMIT, SECRET, "Rate limited");
        expect(anthropic(), false, 401,
                anthropicError("authentication_error", "invalid x-api-key " + SECRET),
                ProviderErrorKind.AUTH, SECRET, "invalid x-api-key");
    }

    @Test
    void anthropicStreamErrorEventMapsOverloadAndRateLimit() throws Exception {
        expect(anthropic(), true, 200,
                anthropicSse("error", anthropicError("overloaded_error",
                        "Overloaded: " + SECRET)),
                ProviderErrorKind.UNAVAILABLE, SECRET, "Overloaded");
        expect(anthropic(), true, 200,
                anthropicSse("error", anthropicError("rate_limit_error",
                        "Rate limited: " + SECRET)),
                ProviderErrorKind.RATE_LIMIT, SECRET, "Rate limited");
    }

    // Gemini envelope: {"error":{"code","message","status"}}.
    @Test
    void geminiStatusErrors() throws Exception {
        expect(gemini(), false, 429,
                geminiError(429, "RESOURCE_EXHAUSTED", "Quota exceeded: " + SECRET),
                ProviderErrorKind.RATE_LIMIT, SECRET, "Quota exceeded");
        expect(gemini(), false, 403,
                geminiError(403, "PERMISSION_DENIED", "Permission denied: " + SECRET),
                ProviderErrorKind.AUTH, SECRET, "Permission denied");
        expect(gemini(), false, 400,
                geminiError(400, "INVALID_ARGUMENT", "Bad argument: " + SECRET),
                ProviderErrorKind.INVALID_REQUEST, SECRET, "Bad argument");
    }

    @Test
    void geminiErrorObjectInASuccessfulResponse() throws Exception {
        expect(gemini(), false, 200,
                geminiError(403, "PERMISSION_DENIED", "API key not valid: " + SECRET),
                ProviderErrorKind.AUTH, SECRET, "API key not valid");
    }

    @Test
    void geminiSafetyBlockIsAContentFilter() throws Exception {
        expect(gemini(), false, 200, "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}",
                ProviderErrorKind.CONTENT_FILTER);
    }

    // Bedrock Converse stream exceptions arrive as named event keys.
    @Test
    void bedrockStreamErrors() throws Exception {
        expect(bedrock(), true, 200,
                bedrockEvent("accessDeniedException", "not authorized: " + SECRET),
                ProviderErrorKind.AUTH, SECRET, "not authorized");
        expect(bedrock(), true, 200,
                bedrockEvent("throttlingException", "slow down: " + SECRET),
                ProviderErrorKind.RATE_LIMIT, SECRET, "slow down");
    }

    // Ollama envelope: {"error":"..."} with an HTTP status.
    @Test
    void ollamaErrorStringMapsByStatusAndNeverLeaks() throws Exception {
        expect(ollama(), false, 404,
                ollamaError("model 'fixture-model' not found: " + SECRET),
                ProviderErrorKind.INVALID_REQUEST, SECRET, "not found");
        expect(ollama(), false, 500,
                ollamaError("internal failure: " + SECRET),
                ProviderErrorKind.UNAVAILABLE, SECRET, "internal failure");
    }

    @Test
    void paymentRequiredIsAQuotaFailure() throws Exception {
        expect(openAi(), false, 402,
                openAiError("invalid_request_error", "insufficient_quota",
                        "Insufficient credits: " + SECRET),
                ProviderErrorKind.RATE_LIMIT, SECRET, "Insufficient credits");
    }

    private void expect(ProviderAdapter adapter, boolean streaming, int responseStatus,
                        String body, ProviderErrorKind kind, String... forbidden)
            throws Exception {
        handler.status = responseStatus;
        handler.responseBody = body;
        Throwable error = VendorConformanceSupport.failure(adapter, streaming);
        int expectedStatus = responseStatus >= 400 ? responseStatus : 0;
        VendorConformanceSupport.assertFailure(error, kind, expectedStatus, forbidden);
    }

    private ProviderAdapter openAi() throws IOException {
        return new OpenAiCompatibleAdapter(VendorConformanceSupport.openAi(server.baseUrl()),
                VendorConformanceSupport.store());
    }

    private ProviderAdapter anthropic() throws IOException {
        return new AnthropicAdapter(VendorConformanceSupport.anthropic(server.baseUrl()),
                VendorConformanceSupport.store());
    }

    private ProviderAdapter gemini() throws IOException {
        return new GeminiAdapter(VendorConformanceSupport.gemini(server.baseUrl()),
                VendorConformanceSupport.store());
    }

    private ProviderAdapter ollama() throws IOException {
        return new OllamaAdapter(VendorConformanceSupport.ollama(server.baseUrl()),
                VendorConformanceSupport.store());
    }

    private ProviderAdapter bedrock() throws IOException {
        return new BedrockAdapter(VendorConformanceSupport.bedrock(server.baseUrl()),
                VendorConformanceSupport.store());
    }

    private static String openAiError(String type, String code, String message) {
        String codeJson = code == null ? "null" : "\"" + code + "\"";
        return "{\"error\":{\"message\":\"" + message + "\",\"type\":\"" + type
                + "\",\"param\":null,\"code\":" + codeJson + "}}";
    }

    private static String anthropicError(String type, String message) {
        return "{\"type\":\"error\",\"error\":{\"type\":\"" + type
                + "\",\"message\":\"" + message + "\"}}";
    }

    private static String geminiError(int code, String status, String message) {
        return "{\"error\":{\"code\":" + code + ",\"message\":\"" + message
                + "\",\"status\":\"" + status + "\"}}";
    }

    private static String ollamaError(String message) {
        return "{\"error\":\"" + message + "\"}";
    }

    private static String bedrockEvent(String type, String message) {
        return "event: " + type + "\ndata: {\"" + type + "\":{\"message\":\"" + message
                + "\"}}\n\n";
    }

    private static String sse(String data) {
        return "data: " + data + "\n\n";
    }

    private static String anthropicSse(String type, String data) {
        return "event: " + type + "\ndata: " + data + "\n\n";
    }
}
