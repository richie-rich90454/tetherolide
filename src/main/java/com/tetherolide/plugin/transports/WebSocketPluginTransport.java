package com.tetherolide.plugin.transports;

import com.tetherolide.mcp.http.TokenSource;
import com.tetherolide.policy.ErrorText;
import com.tetherolide.plugin.PluginJson;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** WebSocket JSON-RPC transport for one out-of-process plugin. */
public final class WebSocketPluginTransport implements PluginTransport {

    private static final int MAX_MESSAGE_CHARS = 256 * 1024;
    private static final long DEFAULT_CONNECT_MILLIS = 5000L;
    private static final long DEFAULT_NOTIFY_MILLIS = 30000L;
    private static final long CLOSE_WAIT_MILLIS = 1000L;

    private final String endpoint;
    private final TokenSource tokenSource;
    private final String tokenReference;
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final ConcurrentHashMap<String, CompletableFuture<String>> pending =
        new ConcurrentHashMap<String, CompletableFuture<String>>();

    private URI endpointUri;
    private HttpClient client;
    private WebSocket socket;
    private long connectTimeoutMillis = DEFAULT_CONNECT_MILLIS;
    private volatile boolean connected;
    private volatile String lastError = "";

    public WebSocketPluginTransport(String endpointValue) {
        this(endpointValue, null, "");
    }

    public WebSocketPluginTransport(String endpointValue, TokenSource source, String reference) {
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

    /** Opens the WebSocket handshake with a named listener. */
    public void connect() throws IOException {
        if (connected) {
            return;
        }
        if (endpoint.length() == 0) {
            throw new IOException("Plugin WebSocket endpoint is empty");
        }
        try {
            endpointUri = new URI(endpoint);
        } catch (URISyntaxException error) {
            throw new IOException("Invalid plugin WebSocket endpoint");
        }
        String scheme = endpointUri.getScheme();
        if (!"ws".equals(scheme) && !"wss".equals(scheme)) {
            throw new IOException("Plugin WebSocket endpoint must use ws or wss");
        }
        client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(connectTimeoutMillis))
            .build();
        WebSocket.Listener listener = new PluginSocketListener(this);
        WebSocket.Builder builder = client.newWebSocketBuilder();
        String token = resolveToken();
        if (token.length() > 0) {
            builder.header("Authorization", "Bearer " + token);
        }
        CompletableFuture<WebSocket> future = builder.buildAsync(endpointUri, listener);
        try {
            socket = future.get(connectTimeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Plugin WebSocket connect interrupted");
        } catch (TimeoutException error) {
            throw new IOException("Plugin WebSocket connect timed out");
        } catch (ExecutionException error) {
            throw new IOException("Plugin WebSocket connect failed");
        }
        connected = true;
        lastError = "";
    }

    public boolean isConnected() {
        return connected && socket != null;
    }

    /** Sends one JSON-RPC request and waits for the matching response. */
    public String request(String method, String paramsJson, long timeoutMillis) throws IOException {
        if (!isConnected()) {
            throw new IOException("Plugin WebSocket transport is not connected");
        }
        if (method == null || method.length() == 0) {
            throw new IOException("Plugin request method is empty");
        }
        if (timeoutMillis <= 0L) {
            throw new IOException("Plugin request timeout must be positive");
        }
        String arguments = paramsJson == null ? "{}" : paramsJson;
        String id = Integer.toString(nextId.getAndIncrement());
        String message = "{\"jsonrpc\":\"2.0\",\"id\":" + id
            + ",\"method\":" + PluginJson.quote(method)
            + ",\"params\":" + arguments + "}";
        CompletableFuture<String> future = new CompletableFuture<String>();
        pending.put(id, future);
        try {
            socket.sendText(message, true).get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (Exception error) {
            pending.remove(id);
            throw new IOException("Plugin WebSocket send failed: " + error.getMessage());
        }
        try {
            return future.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (CancellationException error) {
            lastError = "Plugin request canceled: " + id;
            throw new IOException(lastError);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            pending.remove(id);
            throw new IOException("Plugin request interrupted");
        } catch (TimeoutException error) {
            pending.remove(id);
            lastError = "Plugin request timed out after " + timeoutMillis + " ms";
            throw new IOException(lastError);
        } catch (ExecutionException error) {
            pending.remove(id);
            Throwable cause = error.getCause();
            String detail = cause == null ? error.getMessage() : cause.getMessage();
            throw new IOException("Plugin request failed: " + detail);
        }
    }

    /** Sends one JSON-RPC notification without an id. */
    public void notify(String method, String paramsJson) throws IOException {
        if (!isConnected()) {
            return;
        }
        if (method == null || method.length() == 0) {
            throw new IOException("Plugin notification method is empty");
        }
        String arguments = paramsJson == null ? "{}" : paramsJson;
        String message = "{\"jsonrpc\":\"2.0\",\"method\":" + PluginJson.quote(method)
            + ",\"params\":" + arguments + "}";
        try {
            socket.sendText(message, true).get(DEFAULT_NOTIFY_MILLIS, TimeUnit.MILLISECONDS);
        } catch (Exception error) {
            throw new IOException("Plugin WebSocket notification failed: " + error.getMessage());
        }
    }

    /** Completes one request as canceled and tells the plugin which id to drop. */
    public void cancel(String requestId) {
        CompletableFuture<String> future = pending.remove(requestId);
        if (future == null) {
            return;
        }
        future.completeExceptionally(new CancellationException("Plugin request canceled"));
        String parameters = "{\"ids\":[" + PluginJson.quote(requestId) + "]}";
        String message = "{\"jsonrpc\":\"2.0\",\"method\":\"$/cancel\","
            + "\"params\":" + parameters + "}";
        try {
            if (isConnected()) {
                socket.sendText(message, true);
            }
        } catch (Exception error) {
            lastError = error.getMessage(); // why: cancellation must still unblock the caller
        }
    }

    public void close() {
        connected = false;
        ArrayList<String> ids = new ArrayList<String>(pending.keySet());
        for (int index = 0; index < ids.size(); index++) {
            cancel(ids.get(index));
        }
        if (socket != null) {
            try {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "")
                    .get(CLOSE_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            } catch (Exception error) {
                socket.abort();
            }
        }
    }

    /** Routes one complete JSON-RPC message to its waiting caller. */
    void acceptMessage(String message) {
        String id = PluginJson.field(message, "id");
        if (id.length() == 0) {
            return;
        }
        CompletableFuture<String> future = pending.remove(id);
        if (future == null) {
            return;
        }
        String error = PluginJson.extractRaw(message, "error");
        if (error.length() > 0 && !"null".equals(error)) {
            String messageText = PluginJson.field(error, "message");
            if (messageText.length() == 0) {
                messageText = error;
            }
            future.completeExceptionally(new IOException("Plugin error: "
                    + ErrorText.safe(messageText, "server error")));
            return;
        }
        String result = PluginJson.extractRaw(message, "result");
        if (result.length() == 0) {
            future.completeExceptionally(new IOException("Plugin response missing result"));
            return;
        }
        future.complete(result);
    }

    private String resolveToken() throws IOException {
        if (tokenSource == null || tokenReference.length() == 0) {
            return "";
        }
        // why: the handshake cannot change headers later, so the token is resolved once
        String value = tokenSource.token(tokenReference);
        if (value == null) {
            return "";
        }
        return value;
    }

    /** Named JDK WebSocket listener that reassembles bounded text messages. */
    private static final class PluginSocketListener implements WebSocket.Listener {

        private final WebSocketPluginTransport owner;
        private final StringBuilder message = new StringBuilder();
        private boolean overflow;

        PluginSocketListener(WebSocketPluginTransport transport) {
            this.owner = transport;
        }

        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            if (!overflow) {
                if (message.length() + data.length() > MAX_MESSAGE_CHARS) {
                    message.setLength(0);
                    overflow = true;
                    owner.lastError = "Plugin WebSocket message exceeds 256 KiB limit";
                } else {
                    message.append(data);
                }
            }
            if (last) {
                if (!overflow) {
                    String complete = message.toString();
                    message.setLength(0);
                    owner.acceptMessage(complete);
                }
                overflow = false;
            }
            webSocket.request(1);
            return null; // why: the listener callback has no value to return
        }

        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            owner.connected = false;
            ArrayList<String> ids = new ArrayList<String>(owner.pending.keySet());
            for (int index = 0; index < ids.size(); index++) {
                CompletableFuture<String> future = owner.pending.remove(ids.get(index));
                if (future != null) {
                    future.completeExceptionally(new IOException("Plugin WebSocket closed"));
                }
            }
            return null; // why: the close callback has no value to return
        }

        public void onError(WebSocket webSocket, Throwable error) {
            String detail = error.getMessage();
            owner.lastError = ErrorText.safe(detail, "Plugin WebSocket error");
        }
    }
}
