package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

/** Shared vendor-conformance fixtures: local accounts, descriptors and failure assertions. */
final class VendorConformanceSupport {

    /** Marker credential planted in every canned error body; it must never be echoed. */
    static final String SECRET = "vendor-conformance-secret-key";

    static final String MODEL = "fixture-model";

    private VendorConformanceSupport() {
    }

    static ProviderAccount account() {
        ProviderAccount account = new ProviderAccount();
        account.setCredentialRef("vendor-key");
        return account;
    }

    static MemoryCredentialStore store() throws IOException {
        MemoryCredentialStore store = new MemoryCredentialStore();
        store.store("vendor-key", SECRET);
        store.store("aws-access", "AKIDCONFORMANCE");
        store.store("aws-secret", "aws-conformance-secret");
        store.store("aws-session", "aws-session-token");
        return store;
    }

    static ProviderDescriptor openAi(String baseUrl) {
        return descriptor("openai-fixture", "openai", baseUrl, "/v1/models");
    }

    static ProviderDescriptor anthropic(String baseUrl) {
        return descriptor("anthropic-fixture", "anthropic", baseUrl, "/v1/models");
    }

    static ProviderDescriptor gemini(String baseUrl) {
        return descriptor("gemini-fixture", "gemini", baseUrl, "/v1beta/models");
    }

    static ProviderDescriptor ollama(String baseUrl) {
        return descriptor("ollama-fixture", "ollama", baseUrl, "/api/tags");
    }

    static ProviderDescriptor bedrock(String baseUrl) {
        ProviderDescriptor descriptor = descriptor("bedrock-fixture", "bedrock", baseUrl, "");
        descriptor.setAuthType("aws-sigv4");
        descriptor.setMetadataJson("{\"signing\":\"aws-sigv4\",\"region\":\"us-east-1\","
                + "\"service\":\"bedrock\",\"accessKeyRef\":\"aws-access\","
                + "\"secretKeyRef\":\"aws-secret\",\"sessionTokenRef\":\"aws-session\"}");
        return descriptor;
    }

    static InferenceRequest request(boolean streaming) {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account());
        request.setModelId(MODEL);
        request.setStreaming(streaming);
        request.setTemperature(0.2);
        request.getMessages().add(new RequestMessage("user", "Hello"));
        return request;
    }

    /** Runs one inference and returns the failure the listener received. */
    static Throwable failure(ProviderAdapter adapter, boolean streaming) throws InterruptedException {
        RecordingListener listener = new RecordingListener();
        adapter.execute(request(streaming), listener);
        assertTrue(listener.finished.await(5, TimeUnit.SECONDS), "adapter did not finish");
        assertNotNull(listener.error, "adapter reported no error");
        return listener.error;
    }

    static void assertFailure(Throwable error, ProviderErrorKind kind, int status,
                              String... forbidden) {
        assertTrue(error instanceof ProviderFailure, "expected a ProviderFailure but was " + error);
        ProviderFailure failure = (ProviderFailure) error;
        assertEquals(kind, failure.getKind(), "kind for " + failure.getMessage());
        assertEquals(status, failure.getStatus(), "status for " + failure.getMessage());
        String text = messages(failure);
        for (int index = 0; index < forbidden.length; index++) {
            assertFalse(text.contains(forbidden[index]),
                    "error leaked '" + forbidden[index] + "': " + text);
        }
    }

    static String messages(Throwable failure) {
        StringBuilder text = new StringBuilder();
        Throwable current = failure;
        int depth = 0;
        while (current != null && depth < 16) {
            if (current.getMessage() != null) {
                text.append(current.getMessage()).append('\n');
            }
            current = current.getCause();
            depth++;
        }
        return text.toString();
    }

    private static ProviderDescriptor descriptor(String id, String protocol, String baseUrl,
                                                 String modelsPath) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId(id);
        descriptor.setProtocol(protocol);
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath(modelsPath);
        return descriptor;
    }
}
