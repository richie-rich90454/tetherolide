package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Client for the Agent Client Protocol over stdio JSON-RPC. */
public class AcpHarnessAdapter implements HarnessAdapter, InspectableHarness,
        ApprovalHarness, ArtifactHarness {

    private static final int MAX_PENDING_APPROVALS = 32;
    private static final int MAX_ARTIFACTS = 64;

    private final String executable;
    private final String arguments;
    private final JsonRpcTransport transport;
    private final Map<String, String> sessions = new HashMap<String, String>();
    private final Map<String, HarnessSessionInfo> sessionInfo =
        new HashMap<String, HarnessSessionInfo>();
    private final ArrayList<HarnessApproval> pending = new ArrayList<HarnessApproval>();
    private final ArrayList<HarnessArtifact> artifacts = new ArrayList<HarnessArtifact>();
    private final Map<String, String> requestIdsByPayload = new HashMap<String, String>();
    private int approvalCounter;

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
        descriptor.setStreaming(Boolean.TRUE);
        descriptor.setTools(Boolean.TRUE);
        descriptor.setApprovals(Boolean.TRUE);
        descriptor.setArtifacts(Boolean.TRUE);
        descriptor.setSessions(Boolean.TRUE);
        descriptor.setStructuredEvents(Boolean.TRUE);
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
        HarnessSessionInfo info = new HarnessSessionInfo(sessionId);
        info.setWorkspace(workspace);
        info.setState("created");
        sessionInfo.put(sessionId, info);
        return sessionId;
    }

    public void submit(String sessionId, String prompt, HarnessListener listener) throws Exception {
        transport.setNotificationHandler(new AcpNotificationHandler(listener, sessionId));
        transport.setRequestHandler(new AcpRequestHandler());
        String params = "{\"sessionId\":" + McpJson.quote(sessionId)
            + ",\"prompt\":[{\"type\":\"text\",\"text\":" + McpJson.quote(prompt) + "}]}";
        String result;
        try {
            result = transport.request("session/prompt", params, 600);
        } catch (IOException error) {
            listener.onError(error.getMessage() == null ? "ACP request failed" : error.getMessage());
            throw error;
        }
        String stopReason = McpJson.field(result, "stopReason");
        updateState(sessionId, stopReason.length() == 0 ? "end_turn" : stopReason);
        listener.onComplete(stopReason.length() == 0 ? "end_turn" : stopReason);
    }

    public void cancel(String sessionId) throws Exception {
        transport.notify("session/cancel", "{\"sessionId\":" + McpJson.quote(sessionId) + "}");
        updateState(sessionId, "cancelled");
    }

    public void terminate(String sessionId) throws Exception {
        sessions.remove(sessionId);
        sessionInfo.remove(sessionId);
        transport.close();
    }

    public HarnessSessionInfo inspectSession(String sessionId) throws Exception {
        HarnessSessionInfo info = sessionInfo.get(sessionId);
        if (info == null) {
            info = new HarnessSessionInfo(sessionId);
        }
        return info;
    }

    public List<HarnessApproval> pendingApprovals() {
        synchronized (pending) {
            return new ArrayList<HarnessApproval>(pending);
        }
    }

    public void resolveApproval(String sessionId, String approvalId, boolean approved,
                                String feedback) throws Exception {
        HarnessApproval match = null;
        synchronized (pending) {
            for (int index = 0; index < pending.size(); index++) {
                if (pending.get(index).getId().equals(approvalId)) {
                    match = pending.get(index);
                }
            }
        }
        if (match == null) {
            throw new IOException("Unknown ACP approval: " + approvalId);
        }
        String requestId;
        synchronized (requestIdsByPayload) {
            requestId = requestIdsByPayload.remove(match.getPayloadJson());
        }
        if (requestId == null) {
            throw new IOException(TRANSPORT_GAP);
        }
        transport.respond(requestId, permissionResult(match.getPayloadJson(), approved));
        synchronized (pending) {
            pending.remove(match);
        }
    }

    private static String permissionResult(String payload, boolean approved) {
        if (!approved) {
            return "{\"outcome\":{\"outcome\":\"cancelled\"}}";
        }
        String optionId = McpJson.field(payload, "optionId");
        if (optionId.length() == 0) {
            optionId = "allow";
        }
        return "{\"outcome\":{\"outcome\":\"selected\",\"optionId\":"
            + McpJson.quote(optionId) + "}}";
    }

    public List<HarnessArtifact> artifacts(String sessionId) throws Exception {
        synchronized (artifacts) {
            return new ArrayList<HarnessArtifact>(artifacts);
        }
    }

    private void updateState(String sessionId, String state) {
        HarnessSessionInfo info = sessionInfo.get(sessionId);
        if (info != null) {
            info.setState(state);
        }
    }

    private void record(HarnessEvent event, String sessionId) {
        HarnessSessionInfo info = sessionInfo.get(sessionId);
        if (info != null) {
            info.setLastEvent(event.getMethod());
        }
        if (event.isApproval()) {
            recordApproval(event, sessionId);
        }
        if (event.getKind().equals(HarnessEvent.KIND_TOOL)
                || event.getKind().equals(HarnessEvent.KIND_RESULT)) {
            recordArtifact(event);
        }
    }

    private void recordApproval(HarnessEvent event, String sessionId) {
        String id = event.getRequestId();
        synchronized (pending) {
            if (id.length() == 0) {
                approvalCounter++;
                id = "acp-approval-" + approvalCounter;
            }
            if (pending.size() < MAX_PENDING_APPROVALS) {
                pending.add(new HarnessApproval(id, sessionId, event.getKind(),
                    event.getToolName(), event.getPayloadJson()));
            }
        }
    }

    private void recordArtifact(HarnessEvent event) {
        String payload = event.getPayloadJson();
        String location = McpJson.field(payload, "path");
        if (location.length() == 0) {
            location = McpJson.field(payload, "uri");
        }
        if (location.length() == 0) {
            return;
        }
        synchronized (artifacts) {
            if (artifacts.size() >= MAX_ARTIFACTS) {
                return;
            }
            HarnessArtifact artifact = new HarnessArtifact(
                "acp-artifact-" + (artifacts.size() + 1), location);
            artifact.setLocation(location);
            artifact.setMediaType(McpJson.field(payload, "mimeType"));
            artifacts.add(artifact);
        }
    }

    private static final String TRANSPORT_GAP =
        "ACP permission response is unavailable: no JSON-RPC request id was recorded "
        + "for this approval. Required transport support: respond(String id, "
        + "String resultJson) and respondError(String id, int code, String message).";

    private class AcpRequestHandler implements JsonRpcTransport.RequestHandler {

        public void onRequest(String id, String method, String paramsJson) {
            String lower = method.toLowerCase(Locale.ROOT);
            if (lower.indexOf("permission") < 0 && lower.indexOf("approval") < 0) {
                return;
            }
            synchronized (requestIdsByPayload) {
                if (requestIdsByPayload.size() < MAX_PENDING_APPROVALS) {
                    requestIdsByPayload.put(paramsJson, id);
                }
            }
        }
    }

    private class AcpNotificationHandler implements NotificationHandler {

        private final HarnessListener listener;
        private final String sessionId;

        AcpNotificationHandler(HarnessListener listenerValue, String sessionIdValue) {
            this.listener = listenerValue;
            this.sessionId = sessionIdValue;
        }

        public void onNotification(String method, String paramsJson) {
            HarnessEvent event = HarnessEvent.from(method, paramsJson);
            record(event, sessionId);
            listener.onEvent(method, paramsJson);
            if (listener instanceof TypedHarnessListener) {
                ((TypedHarnessListener) listener).onTypedEvent(event);
            }
            if (event.isError()) {
                String text = event.getText();
                listener.onError(text.length() == 0 ? paramsJson : text);
            }
        }
    }
}
