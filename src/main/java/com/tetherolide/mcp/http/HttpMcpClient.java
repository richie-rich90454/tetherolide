package com.tetherolide.mcp.http;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.mcp.McpClient;
import com.tetherolide.mcp.McpEndpoint;
import com.tetherolide.mcp.McpJson;
import com.tetherolide.mcp.McpNotificationListener;
import com.tetherolide.policy.ErrorText;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Streamable HTTP JSON-RPC client for MCP servers; reads JSON or SSE responses. */
public class HttpMcpClient implements McpEndpoint {

    private static final int MAX_LINE_BYTES = 256 * 1024;
    private static final int DEFAULT_CONNECT_TIMEOUT_SECONDS = 5;
    private static final int DEFAULT_REQUEST_TIMEOUT_SECONDS = 30;

    private final HttpMcpConfig config;
    private final TokenSource tokenSource;
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final ConcurrentHashMap<String, PendingRequest> pending =
        new ConcurrentHashMap<String, PendingRequest>();
    private final ConcurrentHashMap<String, InputStream> streams =
        new ConcurrentHashMap<String, InputStream>();

    private ExecutorService executor;
    private HttpClient httpClient;
    private URI endpointUri;
    private volatile String sessionId = "";
    private int connectTimeoutSeconds = DEFAULT_CONNECT_TIMEOUT_SECONDS;
    private volatile int lastRequestId;
    private volatile boolean connected;
    private volatile String lastError = "";
    private volatile String negotiatedVersion = "";
    private volatile String capabilitiesJson = "{}";
    private volatile String lastNotificationRaw = "";
    private volatile McpNotificationListener notificationListener;

    public HttpMcpClient(HttpMcpConfig configValue, TokenSource tokenSourceValue) {
        this.config = configValue;
        this.tokenSource = tokenSourceValue;
    }

    public HttpMcpClient(HttpMcpConfig configValue) {
        this(configValue, null);
    }

    public boolean isConnected() {
        return connected;
    }

    public String getNegotiatedVersion() {
        return negotiatedVersion;
    }

    public String getCapabilitiesJson() {
        return capabilitiesJson;
    }

    public String getLastNotificationRaw() {
        return lastNotificationRaw;
    }

    public String getLastError() {
        return lastError;
    }

    public void setNotificationListener(McpNotificationListener listener) {
        this.notificationListener = listener;
    }

    public void connect() throws IOException {
        if (!config.isEnabled()) {
            throw new IOException("HTTP MCP server is disabled");
        }
        if (config.getEndpoint().length() == 0) {
            throw new IOException("HTTP MCP endpoint is empty");
        }
        try {
            endpointUri = new URI(config.getEndpoint());
        } catch (URISyntaxException error) {
            throw new IOException("Invalid HTTP MCP endpoint");
        }
        String scheme = endpointUri.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IOException("HTTP MCP endpoint must use http or https");
        }
        executor = Executors.newSingleThreadExecutor();
        httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(connectTimeoutSeconds))
            .executor(executor)
            .build();
        connected = true;
        lastError = "";
    }

    public String initialize() throws IOException {
        String params = "{\"protocolVersion\":" + McpJson.quote(config.getProtocolVersion())
            + ",\"capabilities\":{},\"clientInfo\":{\"name\":\"Tetherolide\",\"version\":\"0.1.0\"}}";
        String reply = request("initialize", params, DEFAULT_REQUEST_TIMEOUT_SECONDS);
        String version = McpJson.field(reply, "protocolVersion");
        negotiatedVersion = version.length() > 0 ? version : config.getProtocolVersion();
        capabilitiesJson = McpClient.extractRaw(reply, "capabilities");
        notify("notifications/initialized", "{}");
        return reply;
    }

    public String listTools() throws IOException {
        return request("tools/list", "{}", DEFAULT_REQUEST_TIMEOUT_SECONDS);
    }

    public String callTool(String name, String argumentsJson) throws IOException {
        String arguments = argumentsJson;
        if (arguments == null || arguments.length() == 0) {
            arguments = "{}";
        }
        String params = "{\"name\":" + McpJson.quote(name) + ",\"arguments\":" + arguments + "}";
        return request("tools/call", params, DEFAULT_REQUEST_TIMEOUT_SECONDS);
    }

    public String request(String method, String paramsJson, int timeoutSeconds) throws IOException {
        if (!connected || httpClient == null) {
            throw new IOException("HTTP MCP server is not connected");
        }
        int numericId = nextId.getAndIncrement();
        String id = Integer.toString(numericId);
        lastRequestId = numericId;
        String message = "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":"
            + McpJson.quote(method) + ",\"params\":" + paramsJson + "}";
        // Register before sending so a cancel during the send is not lost.
        PendingRequest pendingRequest = new PendingRequest();
        pending.put(id, pendingRequest);
        CompletableFuture<HttpResponse<InputStream>> future = post(message, timeoutSeconds);
        pendingRequest.attach(future);
        InputStream stream = null;
        try {
            HttpResponse<InputStream> response = future.get(timeoutSeconds, TimeUnit.SECONDS);
            captureSession(response);
            stream = response.body();
            streams.put(id, stream);
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                // A server may echo credentials into status text, so only the code is reported.
                throw new IOException("MCP server returned HTTP " + status);
            }
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            if (contentType.indexOf("text/event-stream") >= 0) {
                return readSse(stream, id, future);
            }
            return readJson(stream, id, future);
        } catch (CancellationException error) {
            throw failure("MCP request cancelled: " + id);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw failure("MCP request interrupted");
        } catch (IOException error) {
            lastError = error.getMessage();
            if (!(error instanceof McpRemoteError)) {
                // Transport or stream failure: the endpoint must be re-established.
                connected = false;
            }
            throw error;
        } catch (Exception error) {
            // A timeout or failed send means the endpoint is no longer usable as-is.
            connected = false;
            throw failure("MCP request failed: " + error.getMessage());
        } finally {
            streams.remove(id);
            pending.remove(id);
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException closeError) {
                    if (lastError.length() == 0) {
                        lastError = "Failed to close MCP response: " + closeError.getMessage();
                    }
                }
            }
        }
    }

    private IOException failure(String message) {
        lastError = message;
        return new IOException(message);
    }

    public void notify(String method, String paramsJson) throws IOException {
        if (!connected || httpClient == null) {
            return;
        }
        String message = "{\"jsonrpc\":\"2.0\",\"method\":" + McpJson.quote(method)
            + ",\"params\":" + paramsJson + "}";
        CompletableFuture<HttpResponse<InputStream>> future =
            post(message, DEFAULT_REQUEST_TIMEOUT_SECONDS);
        InputStream stream = null;
        try {
            HttpResponse<InputStream> response =
                future.get(DEFAULT_REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            captureSession(response);
            stream = response.body();
            if (response.statusCode() >= 400) {
                throw new IOException("MCP notification failed with HTTP " + response.statusCode());
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("MCP notification interrupted");
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("MCP notification failed: " + error.getMessage());
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException closeError) {
                    if (lastError.length() == 0) {
                        lastError = "Failed to close MCP response: " + closeError.getMessage();
                    }
                }
            }
        }
    }

    public void cancel(String requestId) {
        PendingRequest pendingRequest = pending.get(requestId);
        if (pendingRequest != null) {
            pendingRequest.cancel();
        }
        InputStream stream = streams.get(requestId);
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException error) {
                lastError = error.getMessage();
            }
        }
    }

    public void cancelAll() {
        ArrayList<String> ids = new ArrayList<String>(pending.keySet());
        for (int index = 0; index < ids.size(); index++) {
            cancel(ids.get(index));
        }
    }

    public void close() {
        connected = false;
        cancelAll();
        sessionId = "";
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    /** Streamable HTTP servers may assign a session on initialize and require it on later calls. */
    private void captureSession(HttpResponse<InputStream> response) {
        String value = response.headers().firstValue("Mcp-Session-Id").orElse("");
        if (value.length() > 0) {
            sessionId = value;
        }
    }

    private CompletableFuture<HttpResponse<InputStream>> post(String message, int timeoutSeconds)
            throws IOException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(endpointUri)
            .timeout(Duration.ofSeconds(timeoutSeconds))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .header("MCP-Protocol-Version", negotiatedVersion.length() > 0
                ? negotiatedVersion : config.getProtocolVersion());
        if (sessionId.length() > 0) {
            builder.header("Mcp-Session-Id", sessionId);
        }
        builder.POST(HttpRequest.BodyPublishers.ofString(message, StandardCharsets.UTF_8));
        String token = resolveToken();
        if (token.length() > 0) {
            builder.header("Authorization", "Bearer " + token);
        }
        return httpClient.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
    }

    private String resolveToken() throws IOException {
        if (tokenSource == null || config.getTokenReference().length() == 0) {
            return "";
        }
        // Fetch each time so rotated tokens are used and secrets are never stored here.
        String value = tokenSource.token(config.getTokenReference());
        if (value == null) {
            return "";
        }
        return value;
    }

    private String readJson(InputStream raw, String id,
            CompletableFuture<HttpResponse<InputStream>> future) throws IOException {
        BufferedInputStream input = new BufferedInputStream(raw);
        StringBuilder body = new StringBuilder();
        String line = readBoundedLine(input);
        while (line != null) {
            if (future.isCancelled()) {
                throw new IOException("MCP request cancelled: " + id);
            }
            if (body.length() + line.length() > MAX_LINE_BYTES) {
                throw new IOException("MCP response exceeds 256 KiB limit");
            }
            body.append(line);
            line = readBoundedLine(input);
        }
        if (future.isCancelled()) {
            throw new IOException("MCP request cancelled: " + id);
        }
        String reply = resultFrom(body.toString(), id);
        if (reply == null) {
            // A complete body without our id is a protocol answer, not a dead socket.
            throw new McpRemoteError("MCP response missing for request " + id);
        }
        return reply;
    }

    private String readSse(InputStream raw, String id,
            CompletableFuture<HttpResponse<InputStream>> future) throws IOException {
        BufferedInputStream input = new BufferedInputStream(raw);
        StringBuilder data = new StringBuilder();
        while (true) {
            if (future.isCancelled()) {
                throw new IOException("MCP request cancelled: " + id);
            }
            String line = readBoundedLine(input);
            if (line == null) {
                break;
            }
            if (line.length() == 0) {
                if (data.length() > 0) {
                    String message = data.toString();
                    String messageId = McpJson.field(message, "id");
                    String method = McpJson.field(message, "method");
                    if (messageId.length() == 0 && method.length() > 0) {
                        forwardNotification(message);
                        data.setLength(0);
                        continue;
                    }
                    String reply = resultFrom(message, id);
                    if (reply != null) {
                        return reply;
                    }
                    data.setLength(0);
                }
                continue;
            }
            if (line.charAt(0) == ':' || !line.startsWith("data:")) {
                continue;
            }
            String value = line.substring(5);
            if (value.startsWith(" ")) {
                value = value.substring(1);
            }
            if (data.length() + value.length() > MAX_LINE_BYTES) {
                throw new IOException("MCP SSE event exceeds 256 KiB limit");
            }
            if (data.length() > 0) {
                data.append('\n');
            }
            data.append(value);
        }
        if (future.isCancelled()) {
            throw new IOException("MCP request cancelled: " + id);
        }
        if (data.length() > 0) {
            String message = data.toString();
            String messageId = McpJson.field(message, "id");
            String method = McpJson.field(message, "method");
            if (messageId.length() == 0 && method.length() > 0) {
                forwardNotification(message);
            } else {
                String reply = resultFrom(message, id);
                if (reply != null) {
                    return reply;
                }
            }
        }
        throw new IOException("MCP event stream ended without a response for request " + id);
    }

    /** Keeps the raw server message and forwards its params without reshaping them. */
    private void forwardNotification(String message) {
        String method = McpJson.field(message, "method");
        if (method.length() == 0) {
            return;
        }
        lastNotificationRaw = message;
        McpNotificationListener listener = notificationListener;
        if (listener != null) {
            listener.onNotification(method, McpClient.extractRaw(message, "params"));
        }
    }

    private static String readBoundedLine(BufferedInputStream input) throws IOException {
        // Bound every line so a hostile stream cannot exhaust memory.
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int value = input.read();
        while (value != -1 && value != '\n') {
            if (buffer.size() >= MAX_LINE_BYTES) {
                throw new IOException("MCP response line exceeds 256 KiB limit");
            }
            buffer.write(value);
            value = input.read();
        }
        if (value == -1 && buffer.size() == 0) {
            return null; // why: end of stream with nothing buffered
        }
        String line = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        if (line.length() > 0 && line.charAt(line.length() - 1) == '\r') {
            return line.substring(0, line.length() - 1);
        }
        return line;
    }

    private static String resultFrom(String json, String expectedId) throws IOException {
        String actualId = McpJson.field(json, "id");
        if (!expectedId.equals(actualId)) {
            return null; // why: the reply id does not match the request
        }
        if (hasTopLevelField(json, "error")) {
            throw new McpRemoteError("MCP error: "
                    + ErrorText.safe(McpClient.extractRaw(json, "error"), "server error"));
        }
        if (!hasTopLevelField(json, "result")) {
            return null; // why: a reply without a result carries nothing
        }
        return McpClient.extractRaw(json, "result");
    }

    private static boolean hasTopLevelField(String json, String key) {
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                int depth = 0;
                while (parser.nextToken() != null) {
                    JsonToken token = parser.currentToken();
                    if (token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY) {
                        depth++;
                    } else if (token == JsonToken.END_OBJECT || token == JsonToken.END_ARRAY) {
                        depth--;
                    } else if (token == JsonToken.FIELD_NAME && depth == 1
                            && key.equals(parser.currentName())) {
                        return true;
                    }
                }
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return false;
        }
        return false;
    }

    /** Holds a request that may be cancelled before its send future exists. */
    private static final class PendingRequest {

        private CompletableFuture<HttpResponse<InputStream>> future;
        private boolean cancelled;

        synchronized void attach(CompletableFuture<HttpResponse<InputStream>> value) {
            this.future = value;
            if (this.cancelled) {
                value.cancel(true);
            }
        }

        synchronized void cancel() {
            this.cancelled = true;
            if (this.future != null) {
                this.future.cancel(true);
            }
        }
    }
}
