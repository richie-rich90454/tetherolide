package com.tetherolide.mcp;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.policy.ErrorText;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** JSON-RPC 2.0 client for an out-of-process MCP server over stdio. */
public class McpClient implements McpEndpoint {

    private static final int MAX_LINE_CHARS = 256 * 1024;
    private final McpServerConfig config;
    private final ConcurrentHashMap<String, CompletableFuture<String>> pending =
        new ConcurrentHashMap<String, CompletableFuture<String>>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final Object writeLock = new Object();
    private Process process;
    private BufferedWriter writer;
    private Thread readerThread;
    private volatile boolean connected;
    private volatile String lastError;
    private volatile String negotiatedVersion = "";
    private volatile String capabilitiesJson = "{}";
    private volatile String lastNotificationRaw = "";
    private volatile McpNotificationListener notificationListener;

    public McpClient(McpServerConfig configValue) {
        this.config = configValue;
    }

    public boolean isConnected() {
        return connected;
    }

    /** Protocol revision the server accepted; falls back to the requested one. */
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
        ArrayList<String> command = new ArrayList<String>();
        command.add(config.getCommand());
        String arguments = config.getArguments().trim();
        if (arguments.length() > 0) {
            String[] parts = arguments.split(" ");
            for (int index = 0; index < parts.length; index++) {
                if (parts[index].length() > 0) {
                    command.add(parts[index]);
                }
            }
        }
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        copyAllowedEnvironment(builder.environment());
        process = builder.start();
        writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(),
            StandardCharsets.UTF_8));
        readerThread = new Thread(new ResponseReader(), "tetherolide-mcp-reader");
        readerThread.setDaemon(true);
        readerThread.start();
        connected = true;
        String params = "{\"protocolVersion\":" + McpJson.quote(config.getProtocolVersion())
            + ",\"capabilities\":{},\"clientInfo\":{\"name\":\"Tetherolide\",\"version\":\"0.1.0\"}}";
        String result = request("initialize", params, 15);
        recordNegotiation(result, config.getProtocolVersion());
        notify("notifications/initialized", "{}");
    }

    /** Accepts the server's chosen revision and keeps the raw capability object. */
    private void recordNegotiation(String result, String requested) {
        String version = McpJson.field(result, "protocolVersion");
        negotiatedVersion = version.length() > 0 ? version : requested;
        capabilitiesJson = extractRaw(result, "capabilities");
    }

    public String request(String method, String paramsJson, int timeoutSeconds)
            throws IOException {
        if (!connected) {
            throw new IOException("MCP server is not connected");
        }
        int id = nextId.getAndIncrement();
        String idText = Integer.toString(id);
        CompletableFuture<String> future = new CompletableFuture<String>();
        pending.put(idText, future);
        String message = "{\"jsonrpc\":\"2.0\",\"id\":" + idText + ",\"method\":"
            + McpJson.quote(method) + ",\"params\":" + paramsJson + "}";
        synchronized (writeLock) {
            writer.write(message);
            writer.newLine();
            writer.flush();
        }
        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (Exception error) {
            pending.remove(idText);
            lastError = error.getMessage();
            throw new IOException("MCP request failed: " + error.getMessage());
        }
    }

    public void notify(String method, String paramsJson) throws IOException {
        if (!connected) {
            return;
        }
        String message = "{\"jsonrpc\":\"2.0\",\"method\":" + McpJson.quote(method)
            + ",\"params\":" + paramsJson + "}";
        synchronized (writeLock) {
            writer.write(message);
            writer.newLine();
            writer.flush();
        }
    }

    public void close() {
        connected = false;
        failPending("MCP connection closed");
        if (process != null) {
            process.destroy();
        }
        if (readerThread != null) {
            readerThread.interrupt();
        }
    }

    private class ResponseReader implements Runnable {
        public void run() {
            InputStreamReader stream = new InputStreamReader(process.getInputStream(),
                StandardCharsets.UTF_8);
            BufferedReader reader = new BufferedReader(stream);
            try {
                String line = readBoundedLine(reader);
                while (line != null && connected) {
                    if (line.length() > 0 && line.charAt(0) == '{') {
                        dispatchLine(line);
                    }
                    line = readBoundedLine(reader);
                }
                if (connected) {
                    // EOF without close(): the child process died, so callers must not keep waiting.
                    connected = false;
                    lastError = "MCP server closed the connection";
                    failPending(lastError);
                }
            } catch (IOException error) {
                String message = ErrorText.safe(error.getMessage(), "MCP read failed");
                lastError = message;
                connected = false;
                failPending(message);
            }
        }

        private void dispatchLine(String line) {
            String id = McpJson.field(line, "id");
            CompletableFuture<String> future = id.length() == 0 ? null : pending.remove(id);
            if (future != null) {
                if (hasTopLevelField(line, "error")) {
                    future.completeExceptionally(new IOException("MCP error: "
                        + ErrorText.safe(extractRaw(line, "error"), "server error")));
                } else {
                    future.complete(extractRaw(line, "result"));
                }
            } else if (id.length() == 0) {
                forwardNotification(line);
            }
        }
    }

    /** Keeps the raw server message and hands the params to the listener unchanged. */
    private void forwardNotification(String line) {
        String method = McpJson.field(line, "method");
        if (method.length() == 0) {
            return;
        }
        lastNotificationRaw = line;
        McpNotificationListener listener = notificationListener;
        if (listener != null) {
            listener.onNotification(method, extractRaw(line, "params"));
        }
    }

    /** Completes outstanding requests so callers fail fast instead of waiting for a timeout. */
    private void failPending(String message) {
        ArrayList<String> ids = new ArrayList<String>(pending.keySet());
        for (int index = 0; index < ids.size(); index++) {
            CompletableFuture<String> future = pending.remove(ids.get(index));
            if (future != null) {
                future.completeExceptionally(new IOException(message));
            }
        }
    }

    static String readBoundedLine(BufferedReader reader) throws IOException {
        StringBuilder buffer = new StringBuilder();
        int value = reader.read();
        while (value != -1 && value != '\n') {
            if (buffer.length() >= MAX_LINE_CHARS) {
                throw new IOException("MCP response line exceeds 256 KiB limit");
            }
            buffer.append((char) value);
            value = reader.read();
        }
        if (value == -1 && buffer.length() == 0) {
            return null; // why: end of stream with nothing buffered
        }
        if (buffer.length() > 0 && buffer.charAt(buffer.length() - 1) == '\r') {
            return buffer.substring(0, buffer.length() - 1);
        }
        return buffer.toString();
    }

    /** True only when {@code key} is a field of the top-level object, not text in a value. */
    static boolean hasTopLevelField(String json, String key) {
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

    static void copyAllowedEnvironment(Map<String, String> environment) {
        environment.clear();
        copy(environment, "PATH");
        copy(environment, "SYSTEMROOT");
        copy(environment, "TEMP");
    }

    private static void copy(Map<String, String> environment, String name) {
        String value = System.getenv(name);
        if (value != null) {
            environment.put(name, value);
        }
    }

    public static String extractRaw(String json, String key) {
        String marker = "\"" + key + "\"";
        int position = json.indexOf(marker);
        if (position < 0) {
            return "{}";
        }
        int colon = json.indexOf(':', position + marker.length());
        if (colon < 0) {
            return "{}";
        }
        int index = colon + 1;
        while (index < json.length() && Character.isWhitespace(json.charAt(index))) {
            index++;
        }
        if (index >= json.length()) {
            return "{}";
        }
        char opening = json.charAt(index);
        if (opening != '{' && opening != '[') {
            return scalarValue(json, index);
        }
        return balancedValue(json, index, opening);
    }

    private static String scalarValue(String json, int index) {
        int end = index;
        while (end < json.length() && json.charAt(end) != ','
                && json.charAt(end) != '}') {
            end++;
        }
        return json.substring(index, end);
    }

    private static String balancedValue(String json, int index, char opening) {
        char closing = opening == '{' ? '}' : ']';
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int cursor = index; cursor < json.length(); cursor++) {
            char current = json.charAt(cursor);
            if (escaped) {
                escaped = false;
            } else if (current == '\\' && inString) {
                escaped = true;
            } else if (current == '"') {
                inString = !inString;
            } else if (!inString && current == opening) {
                depth++;
            } else if (!inString && current == closing) {
                depth--;
                if (depth == 0) {
                    return json.substring(index, cursor + 1);
                }
            }
        }
        return "{}";
    }
}
