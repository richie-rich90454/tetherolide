package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Version-pinned client for the experimental Codex App Server JSON-RPC interface. */
public class CodexHarnessAdapter implements HarnessAdapter, InspectableHarness,
        ApprovalHarness, ArtifactHarness, HarnessPolicyAware {

    public static final String PINNED_INTERFACE = "codex-app-server-1";

    private static final int MAX_PENDING_APPROVALS = 32;
    private static final int MAX_ARTIFACTS = 64;

    private final String executable;
    private final JsonRpcTransport transport;
    private final Map<String, HarnessSessionInfo> sessionInfo =
        new HashMap<String, HarnessSessionInfo>();
    private final ArrayList<HarnessApproval> pending = new ArrayList<HarnessApproval>();
    private final ArrayList<HarnessArtifact> artifacts = new ArrayList<HarnessArtifact>();
    private final Map<String, String> requestIdsByPayload = new HashMap<String, String>();
    private final HarnessGuard guard = new HarnessGuard("codex");
    private int approvalCounter;

    public CodexHarnessAdapter(String executableValue) {
        this(executableValue, "app-server");
    }

    public CodexHarnessAdapter(String executableValue, String argumentsValue) {
        this.executable = executableValue;
        this.transport = new JsonRpcTransport(executable, argumentsValue, "");
    }

    public void setPermissionGate(HarnessPermissionGate gate) {
        guard.setPermissionGate(gate);
    }

    public void setResourceMonitor(HarnessResourceMonitor monitor) {
        guard.setResourceMonitor(monitor);
    }

    public HarnessDescriptor descriptor() {
        HarnessDescriptor descriptor = new HarnessDescriptor();
        descriptor.setId("codex");
        descriptor.setDisplayName("Codex App Server");
        descriptor.setVersion(PINNED_INTERFACE);
        descriptor.setExperimental(true);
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
        HarnessSessionInfo info = new HarnessSessionInfo(threadId);
        info.setWorkspace(workspace);
        info.setState("thread-started");
        sessionInfo.put(threadId, info);
        return threadId;
    }

    public void submit(String sessionId, String prompt, HarnessListener listener) throws Exception {
        transport.setNotificationHandler(new CodexNotificationHandler(listener, sessionId));
        transport.setRequestHandler(new CodexRequestHandler());
        String params = "{\"threadId\":" + McpJson.quote(sessionId) + ",\"cwd\":\"\",\"input\":[{\"type\":\"text\",\"text\":"
            + McpJson.quote(prompt) + "}]}";
        guard.start(sessionId, new HarnessBudgetControl(this, listener));
        try {
            transport.request("turn/start", params, 900);
        } catch (IOException error) {
            listener.onError(error.getMessage() == null ? "Codex request failed" : error.getMessage());
            throw error;
        } finally {
            guard.stop(sessionId);
        }
    }

    public void cancel(String sessionId) throws Exception {
        transport.request("turn/interrupt", "{\"threadId\":" + McpJson.quote(sessionId) + "}", 20);
        updateState(sessionId, "interrupted");
    }

    public void terminate(String sessionId) throws Exception {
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
            throw new IOException("Unknown Codex approval: " + approvalId);
        }
        String requestId;
        synchronized (requestIdsByPayload) {
            requestId = requestIdsByPayload.remove(match.getPayloadJson());
        }
        if (requestId == null) {
            throw new IOException(TRANSPORT_GAP);
        }
        transport.respond(requestId, approvalResult(approved, feedback));
        synchronized (pending) {
            pending.remove(match);
        }
    }

    private static String approvalResult(boolean approved, String feedback) {
        if (approved) {
            return "{\"decision\":\"approved\"}";
        }
        if (feedback != null && feedback.length() > 0) {
            return "{\"decision\":\"denied\",\"reason\":" + McpJson.quote(feedback) + "}";
        }
        return "{\"decision\":\"denied\"}";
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

    private void record(HarnessEvent event, String sessionId, boolean allowApproval) {
        HarnessSessionInfo info = sessionInfo.get(sessionId);
        if (info != null) {
            info.setLastEvent(event.getMethod());
        }
        if (allowApproval && event.isApproval()) {
            recordApproval(event, sessionId);
        }
        if (event.getMethod().equals("item/completed")) {
            recordItem(event, sessionId);
        }
    }

    private String workspaceOf(String sessionId) {
        HarnessSessionInfo info = sessionInfo.get(sessionId);
        return info == null || info.getWorkspace() == null ? "" : info.getWorkspace();
    }

    /** Refuses an action and answers the upstream request with a denial. */
    private void refusePermission(HarnessPermissionDecision decision, String sessionId,
            String paramsJson, HarnessListener listener) {
        String requestId;
        synchronized (requestIdsByPayload) {
            requestId = requestIdsByPayload.remove(paramsJson);
        }
        if (requestId != null) {
            try {
                transport.respond(requestId, approvalResult(false, decision.getReason()));
            } catch (IOException error) {
                updateState(sessionId, "error");
            }
        }
        updateState(sessionId, "denied");
        listener.onError("Harness permission refused: " + decision.getReason());
    }

    private void recordApproval(HarnessEvent event, String sessionId) {
        String id = event.getRequestId();
        synchronized (pending) {
            if (id.length() == 0) {
                approvalCounter++;
                id = "codex-approval-" + approvalCounter;
            }
            if (pending.size() < MAX_PENDING_APPROVALS) {
                pending.add(new HarnessApproval(id, sessionId, event.getKind(),
                    event.getToolName(), event.getPayloadJson()));
            }
        }
    }

    private void recordItem(HarnessEvent event, String sessionId) {
        String payload = event.getPayloadJson();
        String itemType = McpJson.field(payload, "type");
        updateState(sessionId, "item:" + itemType);
        if (!"fileChange".equals(itemType)) {
            return;
        }
        String location = McpJson.field(payload, "path");
        if (location.length() == 0) {
            return;
        }
        synchronized (artifacts) {
            if (artifacts.size() >= MAX_ARTIFACTS) {
                return;
            }
            HarnessArtifact artifact = new HarnessArtifact(
                "codex-artifact-" + (artifacts.size() + 1), location);
            artifact.setLocation(location);
            artifacts.add(artifact);
        }
    }

    private static final String TRANSPORT_GAP =
        "Codex approval response is unavailable: no JSON-RPC request id was recorded "
        + "for this approval. Required transport support: respond(String id, "
        + "String resultJson) and respondError(String id, int code, String message).";

    private class CodexRequestHandler implements JsonRpcTransport.RequestHandler {

        public void onRequest(String id, String method, String paramsJson) {
            String lower = method.toLowerCase(Locale.ROOT);
            if (lower.indexOf("approval") < 0 && lower.indexOf("permission") < 0) {
                return;
            }
            synchronized (requestIdsByPayload) {
                if (requestIdsByPayload.size() < MAX_PENDING_APPROVALS) {
                    requestIdsByPayload.put(paramsJson, id);
                }
            }
        }
    }

    private class CodexNotificationHandler implements NotificationHandler {

        private final HarnessListener listener;
        private final String sessionId;

        CodexNotificationHandler(HarnessListener listenerValue, String sessionIdValue) {
            this.listener = listenerValue;
            this.sessionId = sessionIdValue;
        }

        public void onNotification(String method, String paramsJson) {
            HarnessEvent event = HarnessEvent.from(method, paramsJson);
            guard.recordEvent(sessionId, paramsJson);
            guard.recordCpu(sessionId, transport.processCpuMillis());
            HarnessPermissionDecision decision = guard.check(event, sessionId,
                workspaceOf(sessionId), false);
            boolean refuse = decision.isDenied()
                || (decision.isAsk() && !event.isApproval());
            record(event, sessionId, !refuse);
            listener.onEvent(method, paramsJson);
            if (listener instanceof TypedHarnessListener) {
                ((TypedHarnessListener) listener).onTypedEvent(event);
            }
            if (refuse) {
                refusePermission(decision, sessionId, paramsJson, listener);
                return;
            }
            if (event.isError()) {
                String text = event.getText();
                listener.onError(text.length() == 0 ? paramsJson : text);
            }
            if ("turn/completed".equals(method)) {
                String status = McpJson.field(paramsJson, "status");
                updateState(sessionId, status.length() == 0 ? "completed" : status);
                listener.onComplete(status.length() == 0 ? "completed" : status);
            }
        }
    }
}
