package com.tetherolide.provider;

import static com.tetherolide.provider.VendorConformanceSupport.SECRET;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Documented authentication header shape per adapter family, asserted against
 * a local fixture server. No vendor endpoint is contacted.
 */
class VendorAuthHeaderConformanceTest {

    private static final String MODELS = "{\"object\":\"list\",\"data\":[{\"id\":\"m1\"}]}";
    private static final String OLLAMA_TAGS = "{\"models\":[{\"name\":\"m1:latest\"}]}";
    private static final String BEDROCK_MODELS =
            "{\"modelSummaries\":[{\"modelId\":\"m1\",\"modelName\":\"M1\"}]}";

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

    @Test
    void openAiCompatibleSendsBearerAuthorization() throws Exception {
        handler.responseBody = MODELS;
        discover(new OpenAiCompatibleAdapter(VendorConformanceSupport.openAi(server.baseUrl()),
                VendorConformanceSupport.store()));
        Assertions.assertEquals("Bearer " + SECRET, handler.header("Authorization"));
        Assertions.assertEquals("", handler.header("x-api-key"));
        Assertions.assertEquals("", handler.header("x-goog-api-key"));
    }

    @Test
    void anthropicSendsApiKeyAndVersion() throws Exception {
        handler.responseBody = MODELS;
        discover(new AnthropicAdapter(VendorConformanceSupport.anthropic(server.baseUrl()),
                VendorConformanceSupport.store()));
        Assertions.assertEquals(SECRET, handler.header("x-api-key"));
        Assertions.assertEquals("2023-06-01", handler.header("anthropic-version"));
        Assertions.assertEquals("", handler.header("Authorization"));
    }

    @Test
    void geminiSendsGoogleApiKey() throws Exception {
        handler.responseBody = MODELS;
        discover(new GeminiAdapter(VendorConformanceSupport.gemini(server.baseUrl()),
                VendorConformanceSupport.store()));
        Assertions.assertEquals(SECRET, handler.header("x-goog-api-key"));
        Assertions.assertEquals("", handler.header("Authorization"));
    }

    @Test
    void ollamaSendsBearerWhenACredentialIsConfigured() throws Exception {
        handler.responseBody = OLLAMA_TAGS;
        discover(new OllamaAdapter(VendorConformanceSupport.ollama(server.baseUrl()),
                VendorConformanceSupport.store()));
        Assertions.assertEquals("Bearer " + SECRET, handler.header("Authorization"));
    }

    @Test
    void bedrockSignsWithSigV4() throws Exception {
        handler.responseBody = BEDROCK_MODELS;
        discover(new BedrockAdapter(VendorConformanceSupport.bedrock(server.baseUrl()),
                VendorConformanceSupport.store()));
        String authorization = handler.header("Authorization");
        Assertions.assertTrue(
                authorization.startsWith("AWS4-HMAC-SHA256 Credential=AKIDCONFORMANCE/"),
                authorization);
        Assertions.assertTrue(authorization.contains("/us-east-1/bedrock/aws4_request"),
                authorization);
        Assertions.assertTrue(authorization.contains("SignedHeaders="), authorization);
        Assertions.assertTrue(handler.header("x-amz-date").matches("\\d{8}T\\d{6}Z"),
                handler.header("x-amz-date"));
        Assertions.assertTrue(handler.header("x-amz-content-sha256").matches("[0-9a-f]{64}"),
                handler.header("x-amz-content-sha256"));
        Assertions.assertEquals("aws-session-token", handler.header("x-amz-security-token"));
        Assertions.assertFalse(authorization.contains("aws-conformance-secret"), authorization);
    }

    private static void discover(ProviderAdapter adapter) throws Exception {
        adapter.discoverModels(VendorConformanceSupport.account())
                .toCompletableFuture().get(5, TimeUnit.SECONDS);
    }
}
