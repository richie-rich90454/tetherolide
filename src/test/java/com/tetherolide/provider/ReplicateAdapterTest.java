package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Replicate prediction protocol against a local scripted HTTP fixture. */
class ReplicateAdapterTest {

    @Test
    void createsPollsAndMapsSucceededPrediction() throws Exception {
        ScriptedHandler handler = new ScriptedHandler();
        TestHttpServer server = new TestHttpServer(handler);
        try {
            String base = server.baseUrl();
            String urls = "\"urls\":{\"get\":\"" + base + "/v1/predictions/p1\","
                    + "\"cancel\":\"" + base + "/v1/predictions/p1\"}";
            handler.add(201, "{\"id\":\"p1\",\"status\":\"starting\"," + urls + "}");
            handler.add(200, "{\"id\":\"p1\",\"status\":\"processing\"," + urls + "}");
            handler.add(200, "{\"id\":\"p1\",\"status\":\"succeeded\"," + urls
                    + ",\"output\":[\"Hello\",\" world\"],"
                    + "\"metrics\":{\"input_token_count\":7,\"output_token_count\":2}}");
            ReplicateAdapter adapter = new ReplicateAdapter(descriptor(base), store());
            RecordingListener listener = new RecordingListener();
            InferenceHandle handle = adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(15, TimeUnit.SECONDS));
            assertTrue(handle.isDone());
            assertNull(listener.error);
            assertEquals("Hello world", text(listener));
            TokenUsage usage = first(listener, InferenceChunk.USAGE).getUsage();
            assertEquals(7, usage.getPromptTokens());
            assertEquals(2, usage.getCompletionTokens());
            assertTrue(listener.complete);
            assertEquals("Bearer test-token", handler.request(0).getAuthorization());
            assertEquals("wait", handler.request(0).getPrefer());
            assertTrue(handler.request(0).getBody().contains("\"model\":\"owner/model\""));
            assertTrue(handler.request(0).getBody().contains("\"prompt\""));
        } finally {
            server.stop();
        }
    }

    @Test
    void normalizesAFailedPredictionWithoutEchoingProviderText() throws Exception {
        ScriptedHandler handler = new ScriptedHandler();
        TestHttpServer server = new TestHttpServer(handler);
        try {
            String base = server.baseUrl();
            handler.add(201, "{\"id\":\"p1\",\"status\":\"starting\",\"urls\":{\"get\":\""
                    + base + "/v1/predictions/p1\"}}");
            handler.add(200, "{\"id\":\"p1\",\"status\":\"failed\","
                    + "\"error\":\"boom secret-xyz\"}");
            ReplicateAdapter adapter = new ReplicateAdapter(descriptor(base), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), false), listener);
            assertTrue(listener.finished.await(15, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            assertTrue(listener.error instanceof ProviderFailure);
            assertFalse(listener.error.getMessage().contains("boom"));
            assertFalse(listener.error.getMessage().contains("secret-xyz"));
            assertFalse(listener.complete);
        } finally {
            server.stop();
        }
    }

    @Test
    void cancellationDeletesThePrediction() throws Exception {
        ScriptedHandler handler = new ScriptedHandler();
        TestHttpServer server = new TestHttpServer(handler);
        try {
            String base = server.baseUrl();
            handler.add(201, "{\"id\":\"p1\",\"status\":\"starting\",\"urls\":{\"get\":\""
                    + base + "/v1/predictions/p1\",\"cancel\":\"" + base
                    + "/v1/predictions/p1\"}}");
            handler.add(200, "{\"id\":\"p1\",\"status\":\"processing\",\"urls\":{\"get\":\""
                    + base + "/v1/predictions/p1\",\"cancel\":\"" + base
                    + "/v1/predictions/p1\"}}");
            ReplicateAdapter adapter = new ReplicateAdapter(descriptor(base), store());
            RecordingListener listener = new RecordingListener();
            InferenceHandle handle = adapter.execute(request(account(), false), listener);
            assertTrue(handler.awaitFirstGet(10000),
                    "before GET: " + methods(handler) + " error=" + listener.error);
            handle.cancel();
            assertTrue(handler.awaitMethod("DELETE", 10000), methods(handler));
            assertTrue(handle.isCancelled());
        } finally {
            server.stop();
        }
    }

    @Test
    void streamsPredictionOutputEvents() throws Exception {
        ScriptedHandler handler = new ScriptedHandler();
        TestHttpServer server = new TestHttpServer(handler);
        try {
            String base = server.baseUrl();
            handler.add(201, "{\"id\":\"p1\",\"status\":\"starting\",\"urls\":{\"stream\":\""
                    + base + "/v1/predictions/p1/stream\",\"cancel\":\"" + base
                    + "/v1/predictions/p1\"}}");
            handler.add(200, "event: output\ndata: \"Hel\"\n\n"
                    + "event: output\ndata: [\"lo\",\"!\"]\n\n"
                    + "event: done\ndata: {\"metrics\":{\"input_token_count\":3,"
                    + "\"output_token_count\":2}}\n\n");
            ReplicateAdapter adapter = new ReplicateAdapter(descriptor(base), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account(), true), listener);
            assertTrue(listener.finished.await(15, TimeUnit.SECONDS));
            assertNull(listener.error);
            assertEquals("Hello!", text(listener));
            assertEquals(3, first(listener, InferenceChunk.USAGE).getUsage().getPromptTokens());
            assertEquals("succeeded",
                    first(listener, InferenceChunk.DONE).getFinishReason());
            assertEquals("/v1/predictions/p1/stream", handler.request(1).getPath());
        } finally {
            server.stop();
        }
    }

    private static String methods(ScriptedHandler handler) {
        StringBuilder methods = new StringBuilder("recorded:");
        java.util.List<ScriptedHandler.Recorded> requests = handler.snapshot();
        for (int index = 0; index < requests.size(); index++) {
            methods.append(' ').append(requests.get(index).getMethod())
                    .append(' ').append(requests.get(index).getPath());
        }
        return methods.toString();
    }

    private static ProviderDescriptor descriptor(String baseUrl) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("replicate-test");
        descriptor.setProtocol("replicate");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath("/v1/models");
        return descriptor;
    }

    private static ProviderAccount account() {
        ProviderAccount account = new ProviderAccount();
        account.setCredentialRef("replicate-key");
        return account;
    }

    private static MemoryCredentialStore store() throws Exception {
        MemoryCredentialStore store = new MemoryCredentialStore();
        store.store("replicate-key", "test-token");
        return store;
    }

    private static InferenceRequest request(ProviderAccount account, boolean streaming) {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId("owner/model");
        request.setStreaming(streaming);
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

    private static String text(RecordingListener listener) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < listener.chunks.size(); index++) {
            InferenceChunk chunk = listener.chunks.get(index);
            if (InferenceChunk.DELTA.equals(chunk.getType())) {
                text.append(chunk.getText());
            }
        }
        return text.toString();
    }
}
