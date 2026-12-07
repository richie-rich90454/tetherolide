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

    private final ArrayList<String> command = new ArrayList<String>();
    private final String workspace;
    private final ConcurrentHashMap<String, CompletableFuture<String>> pending =
        new ConcurrentHashMap<String, CompletableFuture<String>>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final Object writeLock = new Object();
    private Process process;
    private BufferedWriter writer;
    private Thread readerThread;
    private volatile boolean connected;
    private volatile NotificationHandler notificationHandler;
    private volatile String lastError;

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

    public boolean isConnected() {
        return connected;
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
        readerThread = new Thread(new ResponseReader(), "tetherolide-harness-reader");
        readerThread.setDaemon(true);
        readerThread.start();
        connected = true;
    }

    public String request(String method, String paramsJson, int timeoutSeconds) throws IOException {
        if (!connected) {
            throw new IOException("Harness process is not connected");
        }
        String id = Integer.toString(nextId.getAndIncrement());
        CompletableFuture<String> future = new CompletableFuture<String>();
        pending.put(id, future);
        try {
            sendMessage("{\"method\":" + McpJson.quote(method) + ",\"id\":" + id
                + ",\"params\":" + paramsJson + "}");
        } catch (IOException error) {
            pending.remove(id);
            throw error;
        }
        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (Exception error) {
            pending.remove(id);
            lastError = ErrorText.safe(error.getMessage(), "unknown error");
            throw new IOException("Harness request failed: " + lastError);
        }
    }

    public void notify(String method, String paramsJson) throws IOException {
        if (!connected) {
            return;
        }
        sendMessage("{\"method\":" + McpJson.quote(method) + ",\"params\":" + paramsJson + "}");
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
                        String id = McpJson.field(line, "id");
                        String method = McpJson.field(line, "method");
                        CompletableFuture<String> future = pending.remove(id);
                        if (future != null) {
                            if (line.indexOf("\"error\"") >= 0) {
                                future.completeExceptionally(new IOException("Harness error: "
                                    + ErrorText.safe(McpClient.extractRaw(line, "error"), "agent error")));
                            } else {
                                future.complete(McpClient.extractRaw(line, "result"));
                            }
                        } else if (method.length() > 0 && notificationHandler != null) {
                            notificationHandler.onNotification(method,
                                McpClient.extractRaw(line, "params"));
                        }
                    }
                    line = readBoundedLine(reader);
                }
            } catch (IOException error) {
                lastError = ErrorText.safe(error.getMessage(), "Harness read failed");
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
            return null;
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
