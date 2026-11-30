package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Provider failures report only status codes, never response bodies or credentials. */
public final class ProviderErrorLeakTest {

    private static final String SECRET = "sk-leaked-provider-key";

    @Test
    public void discoverModelsDoesNotEchoErrorBody() throws Exception {
        StubHandler handler = new StubHandler();
        handler.status = 401;
        handler.modelsJson = "{\"error\":\"unauthorized for " + SECRET + "\"}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            assertStatusOnly(discover(new OpenAiCompatibleAdapter(descriptor(server.baseUrl()),
                store()), account()), "OpenAI");
            assertStatusOnly(discover(new AnthropicAdapter(descriptor(server.baseUrl()),
                store()), account()), "Anthropic");
            assertStatusOnly(discover(new OllamaAdapter(descriptor(server.baseUrl()),
                store()), account()), "Ollama");
        } finally {
            server.stop();
        }
    }

    @Test
    public void inferenceDoesNotEchoErrorBody() throws Exception {
        StubHandler handler = new StubHandler();
        handler.status = 401;
        handler.responseBody = "{\"error\":\"unauthorized for " + SECRET + "\"}";
        TestHttpServer server = new TestHttpServer(handler);
        try {
            assertStatusOnly(execute(new OpenAiCompatibleAdapter(descriptor(server.baseUrl()),
                store()), account()), "OpenAI");
            assertStatusOnly(execute(new AnthropicAdapter(descriptor(server.baseUrl()),
                store()), account()), "Anthropic");
            assertStatusOnly(execute(new OllamaAdapter(descriptor(server.baseUrl()),
                store()), account()), "Ollama");
        } finally {
            server.stop();
        }
    }

    private static Throwable discover(ProviderAdapter adapter, ProviderAccount account)
            throws Exception {
        try {
            adapter.discoverModels(account).toCompletableFuture().get(5, TimeUnit.SECONDS);
            return null;
        } catch (java.util.concurrent.ExecutionException error) {
            return error;
        }
    }

    private static Throwable execute(ProviderAdapter adapter, ProviderAccount account)
            throws Exception {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId("test-model");
        request.setStreaming(false);
        request.setTemperature(0.2);
        request.getMessages().add(new RequestMessage("user", "Hello"));
        RecordingListener listener = new RecordingListener();
        adapter.execute(request, listener);
        listener.finished.await(5, TimeUnit.SECONDS);
        return listener.error;
    }

    private static void assertStatusOnly(Throwable failure, String label) {
        if (failure == null) {
            fail(label + " did not report the HTTP error");
        }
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
        String messages = text.toString();
        assertTrue(messages.contains("401"), label + " error was: " + messages);
        assertFalse(messages.contains(SECRET), label + " leaked the credential: " + messages);
        assertFalse(messages.contains("unauthorized"), label + " echoed the body: " + messages);
    }

    private static ProviderDescriptor descriptor(String baseUrl) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("error-fixture");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath("/v1/models");
        return descriptor;
    }

    private static ProviderAccount account() {
        ProviderAccount account = new ProviderAccount();
        account.setCredentialRef("key-1");
        return account;
    }

    private static MemoryCredentialStore store() throws Exception {
        MemoryCredentialStore store = new MemoryCredentialStore();
        store.store("key-1", SECRET);
        return store;
    }
}
