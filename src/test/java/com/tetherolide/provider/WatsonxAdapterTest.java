package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.domain.TokenUsage;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** IBM watsonx.ai chat protocol against a local scripted HTTP fixture. */
class WatsonxAdapterTest {

    private static final String TOKEN_REPLY =
            "{\"access_token\":\"iam-token-1\",\"expires_in\":3600,\"expiration\":9999999999}";

    private static final String CHAT_REPLY = "{\"id\":\"c1\",\"model_id\":\"ibm/granite\","
            + "\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\","
            + "\"content\":\"Hi there\"},\"finish_reason\":\"stop\"}],"
            + "\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":2}}";

    @Test
    void exchangesTheApiKeyAndParsesTheChatReply() throws Exception {
        ScriptedHandler handler = new ScriptedHandler();
        TestHttpServer server = new TestHttpServer(handler);
        try {
            handler.add(200, TOKEN_REPLY);
            handler.add(200, CHAT_REPLY);
            WatsonxAdapter adapter = new WatsonxAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account("proj-1"), false), listener);
            assertTrue(listener.finished.await(15, TimeUnit.SECONDS));
            assertNull(listener.error);
            assertEquals("Hi there", text(listener));
            TokenUsage usage = first(listener, InferenceChunk.USAGE).getUsage();
            assertEquals(5, usage.getPromptTokens());
            assertEquals(2, usage.getCompletionTokens());
            assertEquals("stop", first(listener, InferenceChunk.DONE).getFinishReason());
            assertTrue(listener.complete);

            ScriptedHandler.Recorded tokenCall = handler.request(0);
            assertEquals("POST", tokenCall.getMethod());
            assertEquals("/identity/token", tokenCall.getPath());
            assertTrue(tokenCall.getBody().contains(
                    "grant_type=urn%3Aibm%3Aparams%3Aoauth%3Agrant-type%3Aapikey"));
            assertTrue(tokenCall.getBody().contains("apikey=test-api-key"));

            ScriptedHandler.Recorded chatCall = handler.request(1);
            assertEquals("Bearer iam-token-1", chatCall.getAuthorization());
            assertEquals("/ml/v1/text/chat", chatCall.getPath());
            assertEquals("version=2024-10-01", chatCall.getQuery());
            assertTrue(chatCall.getBody().contains("\"project_id\":\"proj-1\""));
            assertTrue(chatCall.getBody().contains("\"model_id\":\"ibm/granite-13b-chat\""));
            assertTrue(chatCall.getBody().contains("\"messages\""));
        } finally {
            server.stop();
        }
    }

    @Test
    void cachesTheIamTokenUntilExpiry() throws Exception {
        ScriptedHandler handler = new ScriptedHandler();
        TestHttpServer server = new TestHttpServer(handler);
        try {
            handler.add(200, TOKEN_REPLY);
            handler.add(200, CHAT_REPLY);
            WatsonxAdapter adapter = new WatsonxAdapter(descriptor(server.baseUrl()), store());
            RecordingListener firstRun = new RecordingListener();
            adapter.execute(request(account("proj-1"), false), firstRun);
            assertTrue(firstRun.finished.await(15, TimeUnit.SECONDS));
            RecordingListener secondRun = new RecordingListener();
            adapter.execute(request(account("proj-1"), false), secondRun);
            assertTrue(secondRun.finished.await(15, TimeUnit.SECONDS));
            assertEquals(1, countPath(handler, "/identity/token"));
            assertEquals(2, countPath(handler, "/ml/v1/text/chat"));
        } finally {
            server.stop();
        }
    }

    @Test
    void normalizesUnauthorizedWithoutEchoingSecrets() throws Exception {
        ScriptedHandler handler = new ScriptedHandler();
        TestHttpServer server = new TestHttpServer(handler);
        try {
            handler.add(200, TOKEN_REPLY);
            handler.add(401, "{\"errors\":[{\"message\":\"bad token iam-token-1\"}]}");
            WatsonxAdapter adapter = new WatsonxAdapter(descriptor(server.baseUrl()), store());
            RecordingListener listener = new RecordingListener();
            adapter.execute(request(account("proj-1"), false), listener);
            assertTrue(listener.finished.await(15, TimeUnit.SECONDS));
            assertNotNull(listener.error);
            assertTrue(listener.error instanceof ProviderFailure);
            ProviderFailure failure = (ProviderFailure) listener.error;
            assertEquals(ProviderErrorKind.AUTH, failure.getKind());
            assertFalse(failure.getMessage().contains("iam-token-1"));
            assertFalse(failure.getMessage().contains("test-api-key"));
            assertFalse(listener.complete);
        } finally {
            server.stop();
        }
    }

    private static int countPath(ScriptedHandler handler, String path) {
        List<ScriptedHandler.Recorded> requests = handler.snapshot();
        int total = 0;
        for (int index = 0; index < requests.size(); index++) {
            if (path.equals(requests.get(index).getPath())) {
                total++;
            }
        }
        return total;
    }

    private static ProviderDescriptor descriptor(String baseUrl) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("watsonx-test");
        descriptor.setProtocol("watsonx");
        descriptor.setBaseUrl(baseUrl);
        descriptor.setModelsPath("/ml/v1/foundation_model_specs");
        descriptor.setMetadataJson("{\"version\":\"2024-10-01\",\"iamTokenUrl\":\""
                + baseUrl + "/identity/token\"}");
        return descriptor;
    }

    private static ProviderAccount account(String projectId) {
        ProviderAccount account = new ProviderAccount();
        account.setCredentialRef("watsonx-key");
        account.setMetadataJson("{\"projectId\":\"" + projectId + "\"}");
        return account;
    }

    private static MemoryCredentialStore store() throws Exception {
        MemoryCredentialStore store = new MemoryCredentialStore();
        store.store("watsonx-key", "test-api-key");
        return store;
    }

    private static InferenceRequest request(ProviderAccount account, boolean streaming) {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account);
        request.setModelId("ibm/granite-13b-chat");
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
