package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Client for the Agent Client Protocol over stdio JSON-RPC. */
public class AcpHarnessAdapter implements HarnessAdapter {

    private final String executable;
    private final String arguments;
    private final JsonRpcTransport transport;
    private final Map<String, String> sessions = new HashMap<String, String>();

    public AcpHarnessAdapter(String executableValue, String argumentsValue) {
        this.executable = executableValue;
        this.arguments = argumentsValue;
        this.transport = new JsonRpcTransport(executable, arguments, "");
    }

    public HarnessDescriptor descriptor() {
        HarnessDescriptor descriptor = new HarnessDescriptor();
        descriptor.setId("acp");
        descriptor.setDisplayName("Agent Client Protocol");
        descriptor.setVersion("1");
        descriptor.setExperimental(false);
        descriptor.setAvailable(!executable.isEmpty());
        return descriptor;
    }

    public String createSession(String workspace) throws Exception {
        if (!transport.isConnected()) {
            transport.connect();
            transport.request("initialize", "{\"protocolVersion\":1,\"clientCapabilities\":{}}", 20);
            transport.notify("initialized", "{}");
        }
        String params = "{\"cwd\":" + McpJson.quote(workspace) + ",\"mcpServers\":[]}";
        String result = transport.request("session/new", params, 30);
        String sessionId = McpJson.field(result, "sessionId");
        sessions.put(sessionId, workspace);
        return sessionId;
    }

    public void submit(String sessionId, String prompt, HarnessListener listener) throws Exception {
        final HarnessListener target = listener;
        transport.setNotificationHandler(new NotificationHandler() {
            public void onNotification(String method, String paramsJson) {
                target.onEvent(method, paramsJson);
            }
        });
        String params = "{\"sessionId\":" + McpJson.quote(sessionId)
            + ",\"prompt\":[{\"type\":\"text\",\"text\":" + McpJson.quote(prompt) + "}]}";
        String result = transport.request("session/prompt", params, 600);
        String stopReason = McpJson.field(result, "stopReason");
        listener.onComplete(stopReason.length() == 0 ? "end_turn" : stopReason);
    }

    public void cancel(String sessionId) throws Exception {
        transport.notify("session/cancel", "{\"sessionId\":" + McpJson.quote(sessionId) + "}");
    }

    public void terminate(String sessionId) throws Exception {
        sessions.remove(sessionId);
        transport.close();
    }
}
