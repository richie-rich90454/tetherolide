package com.tetherolide.provider;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The Messages API rejects two turns with the same role in a row. */
public class AnthropicMessageCoalescingTest {

    private static final String RESPONSE = "{\"content\":[{\"type\":\"text\",\"text\":\"ok\"}],"
            + "\"stop_reason\":\"end_turn\",\"usage\":{\"input_tokens\":1,\"output_tokens\":1}}";

    public AnthropicMessageCoalescingTest() {
    }

    @Test
    public void consecutiveUserTurnsAreCoalescedIntoOneMessage() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = RESPONSE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            AnthropicAdapter adapter = new AnthropicAdapter(descriptor(server.baseUrl()), store());
            InferenceRequest request = baseRequest();
            request.getMessages().add(new RequestMessage("user", "first"));
            request.getMessages().add(new RequestMessage("user", "second"));

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            Assertions.assertTrue(listener.finished.await(5, TimeUnit.SECONDS));

            List<String> messages = Json.elements(Json.object(handler.requestBody).get("messages"));
            Assertions.assertEquals(1, messages.size());
            Map<String, String> only = Json.object(messages.get(0));
            Assertions.assertEquals("user", only.get("role"));
            List<String> blocks = Json.elements(only.get("content"));
            Assertions.assertEquals(2, blocks.size());
            Assertions.assertEquals("first", Json.object(blocks.get(0)).get("text"));
            Assertions.assertEquals("second", Json.object(blocks.get(1)).get("text"));
        } finally {
            server.stop();
        }
    }

    @Test
    public void toolTurnAndResultKeepAlternatingRoles() throws Exception {
        StubHandler handler = new StubHandler();
        handler.responseBody = RESPONSE;
        TestHttpServer server = new TestHttpServer(handler);
        try {
            AnthropicAdapter adapter = new AnthropicAdapter(descriptor(server.baseUrl()), store());
            InferenceRequest request = baseRequest();
            request.getMessages().add(new RequestMessage("user", "task"));
            RequestMessage assistant = new RequestMessage("assistant", "");
            assistant.getToolCalls().add(new ToolCall("toolu_9", "read_file", "{\"path\":\"a\"}"));
            request.getMessages().add(assistant);
            RequestMessage result = new RequestMessage("tool", "contents");
            result.setToolCallId("toolu_9");
            request.getMessages().add(result);

            RecordingListener listener = new RecordingListener();
            adapter.execute(request, listener);
            Assertions.assertTrue(listener.finished.await(5, TimeUnit.SECONDS));

            List<String> messages = Json.elements(Json.object(handler.requestBody).get("messages"));
            Assertions.assertEquals(3, messages.size());
            String previous = "";
            for (int index = 0; index < messages.size(); index++) {
                String role = Json.object(messages.get(index)).get("role");
                Assertions.assertNotEquals(previous, role,
                    "two consecutive messages share the role " + role);
                previous = role;
            }
            List<String> assistantBlocks = Json.elements(
                Json.object(messages.get(1)).get("content"));
            Assertions.assertEquals("tool_use",
                Json.object(assistantBlocks.get(0)).get("type"));
            List<String> resultBlocks = Json.elements(Json.object(messages.get(2)).get("content"));
            Assertions.assertEquals("tool_result",
                Json.object(resultBlocks.get(0)).get("type"));
        } finally {
            server.stop();
        }
    }

    private static InferenceRequest baseRequest() {
        InferenceRequest request = new InferenceRequest();
        request.setAccount(account());
        request.setModelId("claude-test");
        return request;
    }

    private static ProviderDescriptor descriptor(String baseUrl) {
        ProviderDescriptor descriptor = new ProviderDescriptor();
        descriptor.setId("anthropic-coalesce");
        descriptor.setProtocol("anthropic");
        descriptor.setBaseUrl(baseUrl);
        return descriptor;
    }

    private static MemoryCredentialStore store() throws IOException {
        MemoryCredentialStore store = new MemoryCredentialStore();
        store.store("ant-1", "sk-ant-test");
        return store;
    }

    private static ProviderAccount account() {
        ProviderAccount account = new ProviderAccount();
        account.setCredentialRef("ant-1");
        return account;
    }
}
