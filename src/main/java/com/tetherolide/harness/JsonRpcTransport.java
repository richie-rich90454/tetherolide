package com.tetherolide.harness;

import com.tetherolide.mcp.McpClient;
import com.tetherolide.mcp.McpJson;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Bounded newline-delimited JSON-RPC 2.0 transport over a child process. */
public class JsonRpcTransport {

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

    public String getLastError() {
        return lastError;
    }

    public void connect() throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command);
        if (workspace != null && workspace.length() > 0) {
            builder.directory(new java.io.File(workspace));
        }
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
        sendMessage("{\"method\":" + McpJson.quote(method) + ",\"id\":" + id
            + ",\"params\":" + paramsJson + "}");
        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (Exception error) {
            pending.remove(id);
            lastError = error.getMessage();
            throw new IOException("Harness request failed: " + error.getMessage());
        }
    }

    public void notify(String method, String paramsJson) throws IOException {
        if (!connected) {
            return;
        }
        sendMessage("{\"method\":" + McpJson.quote(method) + ",\"params\":" + paramsJson + "}");
    }

    private void sendMessage(String message) throws IOException {
        synchronized (writeLock) {
            writer.write(message);
            writer.newLine();
            writer.flush();
        }
    }

    public void close() {
        connected = false;
        if (process != null) {
            process.destroy();
        }
        if (readerThread != null) {
            readerThread.interrupt();
        }
    }

    private class ResponseReader implements Runnable {
        public void run() {
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                process.getInputStream(), StandardCharsets.UTF_8));
            try {
                String line = reader.readLine();
                while (line != null && connected) {
                    if (line.length() > 0 && line.charAt(0) == '{') {
                        String id = McpJson.field(line, "id");
                        String method = McpJson.field(line, "method");
                        CompletableFuture<String> future = pending.remove(id);
                        if (future != null) {
                            if (line.indexOf("\"error\"") >= 0) {
                                future.completeExceptionally(new IOException(
                                    "Harness error: " + McpClient.extractRaw(line, "error")));
                            } else {
                                future.complete(McpClient.extractRaw(line, "result"));
                            }
                        } else if (method.length() > 0 && notificationHandler != null) {
                            notificationHandler.onNotification(method,
                                McpClient.extractRaw(line, "params"));
                        }
                    }
                    line = reader.readLine();
                }
            } catch (IOException error) {
                lastError = error.getMessage();
            }
        }
    }
}
