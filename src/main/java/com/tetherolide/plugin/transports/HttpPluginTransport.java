package com.tetherolide.plugin.transports;

import com.tetherolide.mcp.http.TokenSource;
import com.tetherolide.policy.ErrorText;
import com.tetherolide.plugin.PluginJson;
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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/** Bounded HTTP JSON-RPC or SSE transport for one out-of-process plugin. */
public final class HttpPluginTransport implements PluginTransport {

    private static final int MAX_RESPONSE_BYTES = 256 * 1024;
    private static final long DEFAULT_CONNECT_MILLIS = 5000L;
    private static final long DEFAULT_NOTIFY_MILLIS = 30000L;

    private final String endpoint;
    private final TokenSource tokenSource;
    private final String tokenReference;
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final ConcurrentHashMap<String, CompletableFuture<HttpResponse<InputStream>>> pending =
        new ConcurrentHashMap<String, CompletableFuture<HttpResponse<InputStream>>>();
    private final ConcurrentHashMap<String, InputStream> streams =
        new ConcurrentHashMap<String, InputStream>();

    private URI endpointUri;
    private HttpClient client;
    private long connectTimeoutMillis = DEFAULT_CONNECT_MILLIS;
    private volatile boolean connected;
    private volatile String lastError = "";

    public HttpPluginTransport(String endpointValue) {
        this(endpointValue, null, "");
    }

    public HttpPluginTransport(String endpointValue, TokenSource source, String reference) {
        this.endpoint = endpointValue == null ? "" : endpointValue;
        this.tokenSource = source;
        this.tokenReference = reference == null ? "" : reference;
    }


    public long getConnectTimeoutMillis() {
        return connectTimeoutMillis;
    }

    public void setConnectTimeoutMillis(long value) {
        this.connectTimeoutMillis = value;
    }

    /** Prepares the JDK HTTP client and validates the endpoint scheme. */
    public void connect() throws IOException {
        if (connected) {
            return;
        }
        if (endpoint.length() == 0) {
            throw new IOException("Plugin HTTP endpoint is empty");
        }
        try {
            endpointUri = new URI(endpoint);
        } catch (URISyntaxException error) {
            throw new IOException("Invalid plugin HTTP endpoint");
        }
        String scheme = endpointUri.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IOException("Plugin HTTP endpoint must use http or https");
        }
        client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(connectTimeoutMillis))
            .build();
        connected = true;
        lastError = "";
    }

    public boolean isConnected() {
        return connected;
    }

    /** Sends one JSON-RPC request and reads a JSON or SSE response. */
    public String request(String method, String paramsJson, long timeoutMillis) throws IOException {
        requireRequest(method, timeoutMillis);
        String arguments = paramsJson == null ? "{}" : paramsJson;
        String id = Integer.toString(nextId.getAndIncrement());
        String message = "{\"jsonrpc\":\"2.0\",\"id\":" + id
            + ",\"method\":" + PluginJson.quote(method)
            + ",\"params\":" + arguments + "}";
        CompletableFuture<HttpResponse<InputStream>> future =
            new CompletableFuture<HttpResponse<InputStream>>();
        pending.put(id, future);
        CompletableFuture<HttpResponse<InputStream>> sent;
        try {
            sent = post(message, timeoutMillis);
        } catch (IOException error) {
            pending.remove(id);
            throw error;
        }
        sent.whenComplete(new ResponseForwarder(future));
        InputStream stream = null;
        try {
            HttpResponse<InputStream> response = future.get(timeoutMillis, TimeUnit.MILLISECONDS);
            stream = response.body();
            streams.put(id, stream);
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                // why: reason text can echo credentials, so only the status code is reported
                throw new IOException("Plugin HTTP status " + status);
            }
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            if (contentType.indexOf("text/event-stream") >= 0) {
                return readSse(stream, id, future);
            }
            return readJson(stream, id, future);
        } catch (CancellationException error) {
            throw failure("Plugin request canceled: " + id);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw failure("Plugin request interrupted");
        } catch (TimeoutException error) {
            throw failure("Plugin request timed out after " + timeoutMillis + " ms");
        } catch (IOException error) {
            lastError = error.getMessage();
            throw error;
        } catch (Exception error) {
            throw failure("Plugin request failed: " + error.getMessage());
        } finally {
            streams.remove(id);
            pending.remove(id);
            closeStream(stream);
        }
    }

    private void requireRequest(String method, long timeoutMillis) throws IOException {
        if (!connected || client == null) {
            throw new IOException("Plugin HTTP transport is not connected");
        }
        if (method == null || method.length() == 0) {
            throw new IOException("Plugin request method is empty");
        }
        if (timeoutMillis <= 0L) {
            throw new IOException("Plugin request timeout must be positive");
        }
    }

    private IOException failure(String message) {
        lastError = message;
        return new IOException(message);
    }

    /** Sends one JSON-RPC notification and ignores any response body. */
    public void notify(String method, String paramsJson) throws IOException {
        if (!connected || client == null) {
            return;
        }
        if (method == null || method.length() == 0) {
            throw new IOException("Plugin notification method is empty");
        }
        String arguments = paramsJson == null ? "{}" : paramsJson;
        String message = "{\"jsonrpc\":\"2.0\",\"method\":" + PluginJson.quote(method)
            + ",\"params\":" + arguments + "}";
        CompletableFuture<HttpResponse<InputStream>> future = post(message, DEFAULT_NOTIFY_MILLIS);
        InputStream stream = null;
        try {
            HttpResponse<InputStream> response =
                future.get(DEFAULT_NOTIFY_MILLIS, TimeUnit.MILLISECONDS);
            stream = response.body();
            if (response.statusCode() >= 400) {
                throw new IOException("Plugin notification HTTP status " + response.statusCode());
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Plugin notification interrupted");
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("Plugin notification failed: " + error.getMessage());
        } finally {
            closeStream(stream);
        }
    }

    /** Aborts one in-flight request and closes its response stream. */
    public void cancel(String requestId) {
        CompletableFuture<HttpResponse<InputStream>> future = pending.get(requestId);
        if (future != null) {
            future.cancel(true);
        }
        InputStream stream = streams.get(requestId);
        if (stream != null) {
            closeStream(stream);
        }
    }

    public void close() {
        connected = false;
        ArrayList<String> ids = new ArrayList<String>(pending.keySet());
        for (int index = 0; index < ids.size(); index++) {
            cancel(ids.get(index));
        }
    }

    private CompletableFuture<HttpResponse<InputStream>> post(String message, long timeoutMillis)
            throws IOException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(endpointUri)
            .timeout(Duration.ofMillis(timeoutMillis))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .POST(HttpRequest.BodyPublishers.ofString(message, StandardCharsets.UTF_8));
        String token = resolveToken();
        if (token.length() > 0) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
    }

    private String resolveToken() throws IOException {
        if (tokenSource == null || tokenReference.length() == 0) {
            return "";
        }
        // why: resolve each call so rotated tokens are used and never stored here
        String value = tokenSource.token(tokenReference);
        if (value == null) {
            return "";
        }
        return value;
    }

    private static String readJson(InputStream raw, String id,
            CompletableFuture<HttpResponse<InputStream>> future) throws IOException {
        BufferedInputStream input = new BufferedInputStream(raw);
        StringBuilder body = new StringBuilder();
        String line = readBoundedLine(input);
        while (line != null) {
            if (future.isCancelled()) {
                throw new IOException("Plugin request canceled: " + id);
            }
            if (body.length() + line.length() > MAX_RESPONSE_BYTES) {
                throw new IOException("Plugin response exceeds 256 KiB limit");
            }
            body.append(line);
            line = readBoundedLine(input);
        }
        if (future.isCancelled()) {
            throw new IOException("Plugin request canceled: " + id);
        }
        String reply = resultFrom(body.toString(), id);
        if (reply == null) {
            throw new IOException("Plugin response missing for request " + id);
        }
        return reply;
    }

    private static String readSse(InputStream raw, String id,
            CompletableFuture<HttpResponse<InputStream>> future) throws IOException {
        BufferedInputStream input = new BufferedInputStream(raw);
        StringBuilder data = new StringBuilder();
        while (true) {
            if (future.isCancelled()) {
                throw new IOException("Plugin request canceled: " + id);
            }
            String line = readBoundedLine(input);
            if (line == null) {
                break;
            }
            if (line.length() == 0) {
                if (data.length() > 0) {
                    String reply = resultFrom(data.toString(), id);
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
            if (data.length() + value.length() > MAX_RESPONSE_BYTES) {
                throw new IOException("Plugin SSE event exceeds 256 KiB limit");
            }
            if (data.length() > 0) {
                data.append('\n');
            }
            data.append(value);
        }
        if (future.isCancelled()) {
            throw new IOException("Plugin request canceled: " + id);
        }
        if (data.length() > 0) {
            String reply = resultFrom(data.toString(), id);
            if (reply != null) {
                return reply;
            }
        }
        throw new IOException("Plugin SSE stream ended without a response for request " + id);
    }

    private static String readBoundedLine(BufferedInputStream input) throws IOException {
        // why: every line is capped so a hostile stream cannot exhaust memory
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int value = input.read();
        while (value != -1 && value != '\n') {
            if (buffer.size() >= MAX_RESPONSE_BYTES) {
                throw new IOException("Plugin response line exceeds 256 KiB limit");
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
        String actualId = PluginJson.field(json, "id");
        if (!expectedId.equals(actualId)) {
            return null; // why: the reply id does not match the request
        }
        String error = PluginJson.extractRaw(json, "error");
        if (error.length() > 0 && !"null".equals(error)) {
            String message = PluginJson.field(error, "message");
            if (message.length() == 0) {
                message = error;
            }
            throw new IOException("Plugin error: " + ErrorText.safe(message, "server error"));
        }
        String result = PluginJson.extractRaw(json, "result");
        if (result.length() == 0) {
            return null; // why: a reply without a result carries nothing
        }
        return result;
    }

    private static void closeStream(InputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (IOException error) {
            // why: a failed close must not hide the request result
        }
    }

    /** Named forwarder that lets cancel win even before the HTTP response arrives. */
    private static final class ResponseForwarder
            implements BiConsumer<HttpResponse<InputStream>, Throwable> {

        private final CompletableFuture<HttpResponse<InputStream>> target;

        ResponseForwarder(CompletableFuture<HttpResponse<InputStream>> value) {
            this.target = value;
        }

        public void accept(HttpResponse<InputStream> response, Throwable error) {
            if (error != null) {
                target.completeExceptionally(error);
                return;
            }
            if (target.isCancelled()) {
                // why: the canceled caller will never reach its own stream cleanup
                closeStream(response.body());
                return;
            }
            target.complete(response);
        }
    }
}
