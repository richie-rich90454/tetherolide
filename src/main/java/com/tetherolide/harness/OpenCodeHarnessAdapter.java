package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Client for the documented OpenCode server HTTP API. */
public class OpenCodeHarnessAdapter implements HarnessAdapter {

    private final String baseUrl;
    private final HttpClient client;

    public OpenCodeHarnessAdapter(String baseUrlValue) {
        this.baseUrl = baseUrlValue.endsWith("/")
            ? baseUrlValue.substring(0, baseUrlValue.length() - 1) : baseUrlValue;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    public HarnessDescriptor descriptor() {
        HarnessDescriptor descriptor = new HarnessDescriptor();
        descriptor.setId("opencode");
        descriptor.setDisplayName("OpenCode server");
        descriptor.setVersion("documented-server-api");
        descriptor.setExperimental(false);
        descriptor.setAvailable(baseUrl.length() > 0);
        return descriptor;
    }

    public String createSession(String workspace) throws Exception {
        String body = "{\"directory\":" + McpJson.quote(workspace) + "}";
        String response = post("/api/session", body);
        String id = McpJson.field(response, "id");
        if (id.length() == 0) {
            throw new IllegalStateException("OpenCode did not return a session id");
        }
        return id;
    }

    public void submit(String sessionId, String prompt, HarnessListener listener) throws Exception {
        String body = "{\"parts\":[{\"type\":\"text\",\"text\":" + McpJson.quote(prompt) + "}]}";
        post("/api/session/" + sessionId + "/prompt", body);
        post("/api/experimental/session/" + sessionId + "/wait", "{}");
        String messages = get("/api/session/" + sessionId + "/message");
        listener.onEvent("messages", messages);
        listener.onComplete("end_turn");
    }

    public void cancel(String sessionId) throws Exception {
        post("/api/session/" + sessionId + "/interrupt", "{}");
    }

    public void terminate(String sessionId) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(baseUrl + "/api/session/" + sessionId))
            .timeout(Duration.ofSeconds(30))
            .DELETE().build();
        client.send(request, HttpResponse.BodyHandlers.discarding());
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
}
