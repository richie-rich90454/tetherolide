package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.io.IOException;

/** Version-pinned client for the experimental Codex App Server JSON-RPC interface. */
public class CodexHarnessAdapter implements HarnessAdapter {

    public static final String PINNED_INTERFACE = "codex-app-server-1";

    private final String executable;
    private final JsonRpcTransport transport;

    public CodexHarnessAdapter(String executableValue) {
        this(executableValue, "app-server");
    }

    public CodexHarnessAdapter(String executableValue, String argumentsValue) {
        this.executable = executableValue;
        this.transport = new JsonRpcTransport(executable, argumentsValue, "");
    }

    public HarnessDescriptor descriptor() {
        HarnessDescriptor descriptor = new HarnessDescriptor();
        descriptor.setId("codex");
        descriptor.setDisplayName("Codex App Server");
        descriptor.setVersion(PINNED_INTERFACE);
        descriptor.setExperimental(true);
        descriptor.setAvailable(!executable.isEmpty());
        return descriptor;
    }

    public String createSession(String workspace) throws Exception {
        if (!transport.isConnected()) {
            transport.connect();
            String params = "{\"clientInfo\":{\"name\":\"tetherolide\","
                + "\"title\":\"Tetherolide\",\"version\":\"0.1.0\"}}";
            transport.request("initialize", params, 30);
            transport.notify("initialized", "{}");
        }
        String result = transport.request("thread/start",
            "{\"cwd\":" + McpJson.quote(workspace) + "}", 30);
        String threadId = McpJson.field(result, "id");
        if (threadId.length() == 0) {
            throw new IOException("Codex App Server did not return a thread id");
        }
        return threadId;
    }

    public void submit(String sessionId, String prompt, HarnessListener listener) throws Exception {
        final HarnessListener target = listener;
        transport.setNotificationHandler(new NotificationHandler() {
            public void onNotification(String method, String paramsJson) {
                target.onEvent(method, paramsJson);
                if ("turn/completed".equals(method)) {
                    String status = McpJson.field(paramsJson, "status");
                    target.onComplete(status.length() == 0 ? "completed" : status);
                }
            }
        });
        String params = "{\"threadId\":" + McpJson.quote(sessionId) + ",\"cwd\":\"\",\"input\":[{\"type\":\"text\",\"text\":"
            + McpJson.quote(prompt) + "}]}";
        transport.request("turn/start", params, 900);
    }

    public void cancel(String sessionId) throws Exception {
        transport.request("turn/interrupt", "{\"threadId\":" + McpJson.quote(sessionId) + "}", 20);
    }

    public void terminate(String sessionId) throws Exception {
        transport.close();
    }

}
