package com.tetherolide.harness;

import com.tetherolide.mcp.McpClient;
import com.tetherolide.mcp.McpJson;
import com.tetherolide.policy.ErrorText;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Bounded newline-delimited JSON-RPC 2.0 transport over a child process. */
public class JsonRpcTransport {

    private static final int MAX_LINE_CHARS = 256 * 1024;
    private static final int STDERR_TAIL_CHARS = 8 * 1024;
    private static final int MAX_ERROR_TAIL_CHARS = 512;

    private final ArrayList<String> command = new ArrayList<String>();
    private final String workspace;
    private final ConcurrentHashMap<String, CompletableFuture<String>> pending =
        new ConcurrentHashMap<String, CompletableFuture<String>>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final Object writeLock = new Object();
    private final Object pendingLock = new Object();
    private final char[] stderrBuffer = new char[STDERR_TAIL_CHARS];
    private int stderrStart;
    private int stderrCount;
    private Process process;
    private BufferedWriter writer;
    private Thread readerThread;
    private Thread stderrThread;
    private volatile boolean connected;
    private volatile NotificationHandler notificationHandler;
    private volatile RequestHandler requestHandler;
    private volatile String lastError;

    /** Optional receiver for server-initiated JSON-RPC requests. */
    public interface RequestHandler {

        void onRequest(String id, String method, String paramsJson);
    }

    public JsonRpcTransport(String executable, String arguments, String workspaceValue) {
        command.add(executable);
        String trimmed = arguments == null ? "" : arguments.trim();
        if (trimmed.length() > 0) {
            String[] parts = trimmed.split(" ");
            for (int index = 0; index < parts.length; index++) {
                if (parts[index].length() > 0) {
                    command.add(parts[index]);
                }
            }
        }
        this.workspace = workspaceValue;
    }

    public void setNotificationHandler(NotificationHandler handler) {
        this.notificationHandler = handler;
    }

    /** Optional: register a handler for server-initiated requests. */
    public void setRequestHandler(RequestHandler handler) {
        this.requestHandler = handler;
    }

    public boolean isConnected() {
        return connected;
    }

    /** Cumulative CPU time of the child process, or zero when unavailable. */
    public long processCpuMillis() {
        Process current = process;
        if (current == null) {
            return 0L;
        }
        java.util.Optional<java.time.Duration> cpu =
            current.toHandle().info().totalCpuDuration();
        if (!cpu.isPresent()) {
            return 0L;
        }
        return cpu.get().toMillis();
    }

    /** Bounded tail of the child's stderr, oldest characters dropped first. */
    public String stderrTail() {
        synchronized (stderrBuffer) {
            StringBuilder builder = new StringBuilder(stderrCount);
            for (int index = 0; index < stderrCount; index++) {
                builder.append(stderrBuffer[(stderrStart + index) % STDERR_TAIL_CHARS]);
            }
            return builder.toString();
        }
    }

    /** Answers a server-initiated request, echoing its original id. */
    public void respond(String id, String resultJson) throws IOException {
        requireConnected();
        sendMessage("{\"jsonrpc\":\"2.0\",\"id\":" + idToken(id) + ",\"result\":"
            + resultJson + "}");
    }

    /** Answers a server-initiated request with a JSON-RPC error, echoing its id. */
    public void respondError(String id, int code, String message) throws IOException {
        requireConnected();
        sendMessage("{\"jsonrpc\":\"2.0\",\"id\":" + idToken(id) + ",\"error\":{\"code\":"
            + code + ",\"message\":" + McpJson.quote(message) + "}}");
    }

    private void requireConnected() throws IOException {
        if (!connected) {
            throw new IOException("Harness process is not connected");
        }
    }

    private static String idToken(String id) {
        String value = id == null ? "" : id;
        if (value.length() > 0 && isInteger(value)) {
            return value;
        }
        return McpJson.quote(value);
    }

    private static boolean isInteger(String value) {
        int start = value.charAt(0) == '-' ? 1 : 0;
        if (start >= value.length()) {
            return false;
        }
        for (int index = start; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current < '0' || current > '9') {
                return false;
            }
        }
        return true;
    }

    public void connect() throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command);
        if (workspace != null && workspace.length() > 0) {
            builder.directory(new java.io.File(workspace));
        }
        copyAllowedEnvironment(builder.environment());
        process = builder.start();
        writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(),
            StandardCharsets.UTF_8));
        connected = true;
        stderrThread = new Thread(new StderrDrainer(), "tetherolide-harness-stderr");
        stderrThread.setDaemon(true);
        stderrThread.start();
        readerThread = new Thread(new ResponseReader(), "tetherolide-harness-reader");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    public String request(String method, String paramsJson, int timeoutSeconds) throws IOException {
        if (!connected) {
            throw new IOException("Harness process is not connected");
        }
        String id = Integer.toString(nextId.getAndIncrement());
        CompletableFuture<String> future = new CompletableFuture<String>();
        synchronized (pendingLock) {
            if (!connected) {
                throw new IOException("Harness process is not connected");
            }
            pending.put(id, future);
        }
        try {
            sendMessage("{\"jsonrpc\":\"2.0\",\"method\":" + McpJson.quote(method)
                + ",\"id\":" + id + ",\"params\":" + paramsJson + "}");
        } catch (IOException error) {
            pending.remove(id);
            throw error;
        }
        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (Exception error) {
            pending.remove(id);
            Throwable cause = error.getCause();
            String detail = cause == null ? error.getMessage() : cause.getMessage();
            lastError = ErrorText.safe(detail, "unknown error");
            throw new IOException("Harness request failed: " + lastError);
        }
    }

    public void notify(String method, String paramsJson) throws IOException {
        if (!connected) {
            return;
        }
        sendMessage("{\"jsonrpc\":\"2.0\",\"method\":" + McpJson.quote(method)
            + ",\"params\":" + paramsJson + "}");
    }

    private void sendMessage(String message) throws IOException {
        if (message.length() > MAX_LINE_CHARS) {
            throw new IOException("Harness request exceeds the output limit");
        }
        synchronized (writeLock) {
            writer.write(message);
            writer.newLine();
            writer.flush();
        }
    }

    public void close() {
        connected = false;
        if (process != null) {
            terminate(process);
        }
        if (readerThread != null) {
            readerThread.interrupt();
        }
        if (stderrThread != null) {
            stderrThread.interrupt();
        }
    }

    /** Kills descendants deepest-first, gracefully then forcibly, before the parent. */
    private static void terminate(Process process) {
        ArrayList<ProcessHandle> descendants = new ArrayList<ProcessHandle>();
        Iterator<ProcessHandle> handles = process.toHandle().descendants().iterator();
        while (handles.hasNext()) {
            descendants.add(handles.next());
        }
        Collections.reverse(descendants);
        for (int index = 0; index < descendants.size(); index++) {
            descendants.get(index).destroy();
        }
        process.destroy();
        try {
            if (!process.waitFor(1L, TimeUnit.SECONDS)) {
                for (int index = 0; index < descendants.size(); index++) {
                    if (descendants.get(index).isAlive()) {
                        descendants.get(index).destroyForcibly();
                    }
                }
                process.destroyForcibly();
                process.waitFor(1L, TimeUnit.SECONDS);
            }
            for (int index = 0; index < descendants.size(); index++) {
                if (descendants.get(index).isAlive()) {
                    descendants.get(index).destroyForcibly();
                }
            }
        } catch (InterruptedException error) {
            for (int index = 0; index < descendants.size(); index++) {
                if (descendants.get(index).isAlive()) {
                    descendants.get(index).destroyForcibly();
                }
            }
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    private class ResponseReader implements Runnable {
        public void run() {
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                process.getInputStream(), StandardCharsets.UTF_8));
            try {
                String line = readBoundedLine(reader);
                while (line != null && connected) {
                    if (line.length() > 0 && line.charAt(0) == '{') {
                        dispatch(line);
                    }
                    line = readBoundedLine(reader);
                }
            } catch (IOException error) {
                lastError = ErrorText.safe(error.getMessage(), "Harness read failed");
            } finally {
                completePendingOnDisconnect();
            }
        }

        private void dispatch(String line) {
            String id = McpJson.field(line, "id");
            String method = McpJson.field(line, "method");
            if (method.length() > 0) {
                String params = McpClient.extractRaw(line, "params");
                if (id.length() > 0) {
                    RequestHandler handler = requestHandler;
                    if (handler != null) {
                        handler.onRequest(id, method, params);
                    }
                    NotificationHandler notifications = notificationHandler;
                    if (notifications != null) {
                        notifications.onNotification(method, params);
                    }
                } else {
                    NotificationHandler notifications = notificationHandler;
                    if (notifications != null) {
                        notifications.onNotification(method, params);
                    }
                }
                return;
            }
            CompletableFuture<String> future = pending.remove(id);
            if (future == null) {
                return;
            }
            if (line.indexOf("\"error\"") >= 0) {
                future.completeExceptionally(new IOException("Harness error: "
                    + ErrorText.safe(McpClient.extractRaw(line, "error"), "agent error")));
            } else {
                future.complete(McpClient.extractRaw(line, "result"));
            }
        }
    }

    /** Fails every waiting request as soon as the child stops producing replies. */
    private void completePendingOnDisconnect() {
        synchronized (pendingLock) {
            connected = false;
            failPending();
        }
    }

    private void failPending() {
        String message = "Harness process disconnected before the response arrived";
        String tail = stderrTail();
        if (tail.length() > 0) {
            String safeTail = ErrorText.safe(tail, "");
            if (safeTail.length() > MAX_ERROR_TAIL_CHARS) {
                safeTail = safeTail.substring(safeTail.length() - MAX_ERROR_TAIL_CHARS);
            }
            if (safeTail.length() > 0) {
                message = message + ": " + safeTail;
            }
        }
        lastError = ErrorText.safe(message, "Harness process disconnected");
        IOException error = new IOException(lastError);
        Iterator<String> ids = pending.keySet().iterator();
        while (ids.hasNext()) {
            String id = ids.next();
            CompletableFuture<String> future = pending.remove(id);
            if (future != null) {
                future.completeExceptionally(error);
            }
        }
    }

    private class StderrDrainer implements Runnable {
        public void run() {
            InputStreamReader reader = new InputStreamReader(
                process.getErrorStream(), StandardCharsets.UTF_8);
            char[] chunk = new char[1024];
            try {
                int read = reader.read(chunk);
                while (read != -1) {
                    appendStderr(chunk, read);
                    read = reader.read(chunk);
                }
            } catch (IOException error) {
                // The child closed stderr; nothing left to drain.
            }
        }
    }

    private void appendStderr(char[] chunk, int length) {
        synchronized (stderrBuffer) {
            for (int index = 0; index < length; index++) {
                if (stderrCount < STDERR_TAIL_CHARS) {
                    stderrBuffer[(stderrStart + stderrCount) % STDERR_TAIL_CHARS] = chunk[index];
                    stderrCount++;
                } else {
                    stderrBuffer[stderrStart] = chunk[index];
                    stderrStart = (stderrStart + 1) % STDERR_TAIL_CHARS;
                }
            }
        }
    }

    private static String readBoundedLine(BufferedReader reader) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int value = reader.read();
        while (value != -1 && value != '\n') {
            if (buffer.size() >= MAX_LINE_CHARS) {
                throw new IOException("Harness response line exceeds 256 KiB limit");
            }
            buffer.write(value);
            value = reader.read();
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

    private static void copyAllowedEnvironment(Map<String, String> environment) {
        environment.clear();
        copy(environment, "PATH");
        copy(environment, "SYSTEMROOT");
        copy(environment, "TEMP");
        copy(environment, "TMPDIR");
    }

    private static void copy(Map<String, String> environment, String name) {
        String value = System.getenv(name);
        if (value != null) {
            environment.put(name, value);
        }
    }
}
