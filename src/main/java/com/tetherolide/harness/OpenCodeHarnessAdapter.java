package com.tetherolide.harness;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.mcp.McpJson;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Client for the documented OpenCode server HTTP API. */
public class OpenCodeHarnessAdapter implements HarnessAdapter, InspectableHarness,
        ApprovalHarness, ArtifactHarness, HarnessPolicyAware {

    private static final int MAX_STREAM_EVENTS = 1000;
    private static final long STREAM_TIMEOUT_MILLIS = 60000L;
    private static final int MAX_PENDING_APPROVALS = 32;
    private static final int MAX_ARTIFACTS = 64;

    private final String baseUrl;
    private final HttpClient client;
    private final Map<String, HarnessSessionInfo> sessionInfo =
        new HashMap<String, HarnessSessionInfo>();
    private final ArrayList<HarnessApproval> pending = new ArrayList<HarnessApproval>();
    private final HarnessGuard guard = new HarnessGuard("opencode");
    private String providerId = "";
    private String modelId = "";
    private int approvalCounter;

    public OpenCodeHarnessAdapter(String baseUrlValue) {
        this.baseUrl = baseUrlValue.endsWith("/")
            ? baseUrlValue.substring(0, baseUrlValue.length() - 1) : baseUrlValue;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    public void setPermissionGate(HarnessPermissionGate gate) {
        guard.setPermissionGate(gate);
    }

    public void setResourceMonitor(HarnessResourceMonitor monitor) {
        guard.setResourceMonitor(monitor);
    }

    public HarnessDescriptor descriptor() {
        HarnessDescriptor descriptor = new HarnessDescriptor();
        descriptor.setId("opencode");
        descriptor.setDisplayName("OpenCode server");
        descriptor.setVersion("documented-server-api");
        descriptor.setExperimental(false);
        descriptor.setAvailable(baseUrl.length() > 0);
        descriptor.setStreaming(Boolean.TRUE);
        descriptor.setTools(Boolean.TRUE);
        descriptor.setApprovals(Boolean.TRUE);
        descriptor.setArtifacts(Boolean.TRUE);
        descriptor.setSessions(Boolean.TRUE);
        descriptor.setModelSelection(Boolean.TRUE);
        descriptor.setStructuredEvents(Boolean.TRUE);
        return descriptor;
    }

    public String createSession(String workspace) throws Exception {
        String body = "{\"directory\":" + McpJson.quote(workspace) + "}";
        String response = post("/api/session", body);
        String id = McpJson.field(response, "id");
        if (id.length() == 0) {
            throw new IllegalStateException("OpenCode did not return a session id");
        }
        HarnessSessionInfo info = new HarnessSessionInfo(id);
        info.setWorkspace(workspace);
        info.setState("created");
        sessionInfo.put(id, info);
        return id;
    }

    public void submit(String sessionId, String prompt, HarnessListener listener) throws Exception {
        guard.start(sessionId, new HarnessBudgetControl(this, listener));
        try {
            post("/api/session/" + sessionId + "/prompt", promptBody(prompt));
            post("/api/experimental/session/" + sessionId + "/wait", "{}");
            String messages = get("/api/session/" + sessionId + "/message");
            guard.recordEvent(sessionId, messages);
            listener.onEvent("messages", messages);
            listener.onComplete("end_turn");
        } finally {
            guard.stop(sessionId);
        }
    }

    /**
     * Sends the prompt and consumes the server-sent event stream instead of
     * polling the message list after a wait call.
     */
    public void submitStreaming(String sessionId, String prompt, HarnessListener listener)
            throws Exception {
        guard.start(sessionId, new HarnessBudgetControl(this, listener));
        try {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/event"))
                .timeout(Duration.ofSeconds(70))
                .header("Accept", "text/event-stream")
                .GET().build();
            HttpResponse<InputStream> response = client.send(request,
                HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() >= 400) {
                response.body().close();
                throw new IllegalStateException("OpenCode HTTP " + response.statusCode());
            }
            SseReader reader = new SseReader(response.body(), sessionId, listener);
            Thread thread = new Thread(reader, "opencode-sse-reader");
            thread.setDaemon(true);
            thread.start();
            try {
                post("/api/session/" + sessionId + "/prompt", promptBody(prompt));
            } catch (Exception error) {
                reader.stop();
                throw error;
            }
            thread.join(STREAM_TIMEOUT_MILLIS);
            if (thread.isAlive()) {
                reader.stop();
                listener.onError("OpenCode event stream timed out");
            }
        } finally {
            guard.stop(sessionId);
        }
    }

    public void cancel(String sessionId) throws Exception {
        post("/api/session/" + sessionId + "/interrupt", "{}");
        updateState(sessionId, "interrupted");
    }

    public void terminate(String sessionId) throws Exception {
        sessionInfo.remove(sessionId);
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(baseUrl + "/api/session/" + sessionId))
            .timeout(Duration.ofSeconds(30))
            .DELETE().build();
        client.send(request, HttpResponse.BodyHandlers.discarding());
    }

    public HarnessSessionInfo inspectSession(String sessionId) throws Exception {
        HarnessSessionInfo known = sessionInfo.get(sessionId);
        if (known == null) {
            known = new HarnessSessionInfo(sessionId);
        }
        try {
            String response = get("/api/session/" + sessionId);
            String directory = McpJson.field(response, "directory");
            if (directory.length() > 0) {
                known.setWorkspace(directory);
            }
            String state = McpJson.field(response, "state");
            if (state.length() > 0) {
                known.setState(state);
            }
        } catch (Exception error) {
            known.setState("unknown: " + error.getMessage());
        }
        return known;
    }

    public List<HarnessApproval> pendingApprovals() {
        synchronized (pending) {
            return new ArrayList<HarnessApproval>(pending);
        }
    }

    public void resolveApproval(String sessionId, String approvalId, boolean approved,
                                String feedback) throws Exception {
        String body = "{\"response\":"
            + McpJson.quote(approved ? "once" : "reject");
        if (feedback != null && feedback.length() > 0) {
            body = body + ",\"reason\":" + McpJson.quote(feedback);
        }
        body = body + "}";
        post("/api/session/" + sessionId + "/permissions/" + approvalId, body);
        synchronized (pending) {
            for (int index = pending.size() - 1; index >= 0; index--) {
                if (pending.get(index).getId().equals(approvalId)) {
                    pending.remove(index);
                }
            }
        }
    }

    public List<HarnessArtifact> artifacts(String sessionId) throws Exception {
        String messages = get("/api/session/" + sessionId + "/message");
        List<Map<String, String>> parts = collectParts(messages, "file");
        ArrayList<HarnessArtifact> result = new ArrayList<HarnessArtifact>();
        for (int index = 0; index < parts.size() && result.size() < MAX_ARTIFACTS; index++) {
            Map<String, String> part = parts.get(index);
            String location = value(part, "path");
            if (location.length() == 0) {
                location = value(part, "url");
            }
            String name = value(part, "filename");
            if (name.length() == 0) {
                name = location;
            }
            HarnessArtifact artifact = new HarnessArtifact(
                "opencode-artifact-" + (index + 1), name);
            artifact.setLocation(location);
            artifact.setMediaType(value(part, "mime"));
            result.add(artifact);
        }
        return result;
    }

    /** Names of tool parts recorded in the session messages. */
    public List<String> toolNames(String sessionId) throws Exception {
        String messages = get("/api/session/" + sessionId + "/message");
        List<Map<String, String>> parts = collectParts(messages, "tool");
        ArrayList<String> names = new ArrayList<String>();
        for (int index = 0; index < parts.size(); index++) {
            String name = value(parts.get(index), "tool");
            if (name.length() == 0) {
                name = value(parts.get(index), "name");
            }
            names.add(name);
        }
        return names;
    }

    public void selectModel(String provider, String model) {
        this.providerId = provider == null ? "" : provider;
        this.modelId = model == null ? "" : model;
    }

    public String getSelectedProvider() {
        return providerId;
    }

    public String getSelectedModel() {
        return modelId;
    }

    /** Raw provider and model catalog from the documented configuration endpoint. */
    public String listProviders() throws Exception {
        return get("/api/config/providers");
    }

    private String promptBody(String prompt) {
        StringBuilder builder = new StringBuilder("{");
        if (providerId.length() > 0 && modelId.length() > 0) {
            builder.append("\"model\":{\"providerID\":").append(McpJson.quote(providerId))
                .append(",\"modelID\":").append(McpJson.quote(modelId)).append("},");
        }
        builder.append("\"parts\":[{\"type\":\"text\",\"text\":")
            .append(McpJson.quote(prompt)).append("}]}");
        return builder.toString();
    }

    private void updateState(String sessionId, String state) {
        HarnessSessionInfo info = sessionInfo.get(sessionId);
        if (info != null) {
            info.setState(state);
        }
    }

    private String workspaceOf(String sessionId) {
        HarnessSessionInfo info = sessionInfo.get(sessionId);
        return info == null || info.getWorkspace() == null ? "" : info.getWorkspace();
    }

    private void recordApproval(HarnessEvent event, String sessionId) {
        String id = event.getRequestId();
        synchronized (pending) {
            if (id.length() == 0) {
                approvalCounter++;
                id = "opencode-approval-" + approvalCounter;
            }
            if (pending.size() < MAX_PENDING_APPROVALS) {
                pending.add(new HarnessApproval(id, sessionId, event.getKind(),
                    event.getToolName(), event.getPayloadJson()));
            }
        }
    }

    private static String value(Map<String, String> map, String key) {
        String value = map.get(key);
        return value == null ? "" : value;
    }

    /** Flat string fields of every object whose type field matches. */
    private static List<Map<String, String>> collectParts(String json, String type) {
        ArrayList<Map<String, String>> result = new ArrayList<Map<String, String>>();
        if (json == null || json.length() == 0) {
            return result;
        }
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                ArrayList<Map<String, String>> stack = new ArrayList<Map<String, String>>();
                String field = "";
                while (parser.nextToken() != null) {
                    field = collectToken(parser.currentToken(), field, parser, stack, type, result);
                }
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return result;
        }
        return result;
    }

    /** Folds one JSON token into the object stack, returning the current field name. */
    private static String collectToken(JsonToken token, String field, JsonParser parser,
            ArrayList<Map<String, String>> stack, String type,
            ArrayList<Map<String, String>> result) throws IOException {
        if (token == JsonToken.START_OBJECT) {
            stack.add(new HashMap<String, String>());
        } else if (token == JsonToken.FIELD_NAME) {
            return parser.currentName();
        } else if (token == JsonToken.VALUE_STRING && stack.size() > 0) {
            stack.get(stack.size() - 1).put(field, parser.getText());
        } else if (token == JsonToken.END_OBJECT && stack.size() > 0) {
            Map<String, String> object = stack.remove(stack.size() - 1);
            if (type.equals(object.get("type"))) {
                result.add(object);
            }
        }
        return field;
    }

    private String post(String path, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(baseUrl + path))
            .timeout(Duration.ofSeconds(60))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
        HttpResponse<String> response = client.send(request,
            HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 400) {
            throw new IllegalStateException("OpenCode HTTP " + response.statusCode());
        }
        return response.body();
    }

    private String get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(baseUrl + path))
            .timeout(Duration.ofSeconds(60))
            .GET().build();
        HttpResponse<String> response = client.send(request,
            HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 400) {
            throw new IllegalStateException("OpenCode HTTP " + response.statusCode());
        }
        return response.body();
    }

    private class SseReader implements Runnable {

        private final InputStream input;
        private final String sessionId;
        private final HarnessListener listener;
        private volatile boolean running = true;
        private int count;

        SseReader(InputStream inputValue, String sessionIdValue, HarnessListener listenerValue) {
            this.input = inputValue;
            this.sessionId = sessionIdValue;
            this.listener = listenerValue;
        }

        public void run() {
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8));
            try {
                String line = reader.readLine();
                while (running && line != null && count < MAX_STREAM_EVENTS) {
                    if (line.startsWith("data:")) {
                        String payload = line.substring(5).trim();
                        if (payload.length() > 0) {
                            count++;
                            handle(payload);
                        }
                    }
                    line = reader.readLine();
                }
                if (running) {
                    listener.onComplete("stream_closed");
                }
            } catch (IOException error) {
                if (running) {
                    listener.onError("OpenCode event stream failed: " + error.getMessage());
                }
            } finally {
                closeQuietly();
            }
        }

        private void handle(String payload) {
            guard.recordEvent(sessionId, payload);
            if (!matchesSession(payload)) {
                return;
            }
            String type = McpJson.field(payload, "type");
            HarnessEvent event = HarnessEvent.from(type.length() == 0 ? "event" : type, payload);
            HarnessPermissionDecision decision = guard.check(event, sessionId,
                workspaceOf(sessionId), false);
            boolean refuse = decision.isDenied()
                || (decision.isAsk() && !event.isApproval());
            if (refuse) {
                listener.onEvent("event", payload);
                if (listener instanceof TypedHarnessListener) {
                    ((TypedHarnessListener) listener).onTypedEvent(event);
                }
                refusePermission(event, decision, listener);
                return;
            }
            if (event.isApproval()) {
                recordApproval(event, sessionId);
            }
            listener.onEvent("event", payload);
            if (listener instanceof TypedHarnessListener) {
                ((TypedHarnessListener) listener).onTypedEvent(event);
            }
            if (isIdle(payload)) {
                running = false;
                listener.onComplete("idle");
            }
        }

        /** Rejects an upstream permission request or stops the stream on a denial. */
        private void refusePermission(HarnessEvent event, HarnessPermissionDecision decision,
                HarnessListener listener) {
            String approvalId = event.getRequestId();
            if (event.isApproval() && approvalId.length() > 0) {
                String reason = decision.getReason();
                if (reason.length() > 512) {
                    reason = reason.substring(0, 512);
                }
                String body = "{\"response\":\"reject\",\"reason\":"
                    + McpJson.quote(reason) + "}";
                try {
                    post("/api/session/" + sessionId + "/permissions/" + approvalId, body);
                } catch (Exception error) {
                    // The refusal is still reported; the upstream may have closed already.
                }
            } else {
                running = false;
            }
            listener.onError("Harness permission refused: " + decision.getReason());
        }

        private boolean matchesSession(String payload) {
            if (sessionId.length() == 0) {
                return true;
            }
            return payload.indexOf("\"sessionID\":\"" + sessionId + "\"") >= 0
                || payload.indexOf("\"sessionId\":\"" + sessionId + "\"") >= 0
                || payload.indexOf("\"session_id\":\"" + sessionId + "\"") >= 0
                || payload.indexOf("\"id\":\"" + sessionId + "\"") >= 0;
        }

        private boolean isIdle(String payload) {
            return payload.indexOf("\"session.idle\"") >= 0
                || payload.indexOf("\"type\":\"idle\"") >= 0;
        }

        void stop() {
            running = false;
            closeQuietly();
        }

        private void closeQuietly() {
            try {
                input.close();
            } catch (IOException ignored) {
                // Closing the stream only unblocks the reader when stopping.
            }
        }
    }
}
