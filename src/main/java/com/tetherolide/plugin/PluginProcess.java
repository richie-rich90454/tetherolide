package com.tetherolide.plugin;

import com.tetherolide.policy.ErrorText;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** Bounded JSON-RPC 2.0 stdio session with one explicit child process. */
public final class PluginProcess implements PluginLineListener {

    private static final int MAX_REQUEST_CHARS = 60 * 1024;
    private static final long SHUTDOWN_SECONDS = 2L;

    private final ArrayList<String> command;
    private final Path workspace;
    private final ConcurrentHashMap<String, CompletableFuture<String>> pending;
    private final AtomicInteger nextId;
    private final Object writeLock;

    private Process process;
    private BufferedWriter writer;
    private Thread stdoutThread;
    private Thread stderrThread;
    private PluginStreamReader stdoutReader;
    private PluginStreamReader stderrReader;
    private volatile boolean running;
    private boolean closed;
    private int exitCode = -1;
    private String lastError = "";

    public PluginProcess(String executable, List<String> arguments, Path workspaceValue) {
        this.command = new ArrayList<String>();
        if (executable != null && executable.length() > 0) {
            this.command.add(executable);
        }
        if (arguments != null) {
            for (int index = 0; index < arguments.size(); index++) {
                String argument = arguments.get(index);
                if (argument != null) {
                    this.command.add(argument);
                }
            }
        }
        this.workspace = workspaceValue;
        this.pending = new ConcurrentHashMap<String, CompletableFuture<String>>();
        this.nextId = new AtomicInteger(1);
        this.writeLock = new Object();
    }

    public boolean isRunning() {
        return running;
    }

    public int getExitCode() {
        return exitCode;
    }


    public String getStderrTail() {
        return stderrReader == null ? "" : stderrReader.tailText();
    }

    public boolean isOutputTruncated() {
        if (stdoutReader == null || stderrReader == null) {
            return false;
        }
        return stdoutReader.isTruncated() || stderrReader.isTruncated();
    }

    public void start() throws IOException {
        if (running || closed) {
            throw new IOException("Plugin process is already started or closed");
        }
        if (command.isEmpty()) {
            throw new IOException("Plugin process has no executable");
        }
        File executableFile = new File(command.get(0));
        // why: Windows resolves a bare name through .exe, File.isFile does not
        if (!executableFile.isFile() && !new File(command.get(0) + ".exe").isFile()) {
            throw new IOException("Plugin executable not found: " + command.get(0));
        }
        ProcessBuilder builder = new ProcessBuilder(command);
        if (workspace != null) {
            builder.directory(workspace.toFile());
        }
        copyAllowedEnvironment(builder.environment());
        process = builder.start();
        writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(),
            StandardCharsets.UTF_8));
        stdoutReader = new PluginStreamReader(process.getInputStream(), true, this);
        stderrReader = new PluginStreamReader(process.getErrorStream(), false, null);
        stdoutThread = new Thread(stdoutReader, "tetherolide-plugin-stdout");
        stderrThread = new Thread(stderrReader, "tetherolide-plugin-stderr");
        stdoutThread.setDaemon(true);
        stderrThread.setDaemon(true);
        stdoutThread.start();
        stderrThread.start();
        running = true;
    }

    /** Sends one JSON-RPC request and waits at most timeoutMillis milliseconds. */
    public String request(String method, String paramsJson, long timeoutMillis) throws IOException {
        if (!running) {
            throw new IOException("Plugin process is not running");
        }
        if (method == null || method.length() == 0) {
            throw new IOException("Plugin request method is empty");
        }
        String arguments = paramsJson == null ? "{}" : paramsJson;
        String id = Integer.toString(nextId.getAndIncrement());
        CompletableFuture<String> future = new CompletableFuture<String>();
        pending.put(id, future);
        try {
            sendRequest(id, method, arguments);
        } catch (IOException error) {
            pending.remove(id);
            throw error;
        }
        try {
            return future.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            pending.remove(id);
            throw new IOException("Plugin request was interrupted");
        } catch (TimeoutException error) {
            pending.remove(id);
            throw new IOException("Plugin request timed out after " + timeoutMillis + " ms");
        } catch (ExecutionException error) {
            pending.remove(id);
            Throwable cause = error.getCause();
            String message = cause == null ? error.getMessage() : cause.getMessage();
            throw new IOException("Plugin request failed: " + message);
        }
    }

    /** Cancels every outstanding request and notifies the plugin. */
    public void cancel() {
        ArrayList<String> ids = new ArrayList<String>(pending.keySet());
        if (ids.isEmpty()) {
            return;
        }
        StringBuilder parameters = new StringBuilder("{\"ids\":[");
        for (int index = 0; index < ids.size(); index++) {
            if (index > 0) {
                parameters.append(',');
            }
            parameters.append(PluginJson.quote(ids.get(index)));
        }
        parameters.append("]}");
        for (int index = 0; index < ids.size(); index++) {
            CompletableFuture<String> future = pending.remove(ids.get(index));
            if (future != null) {
                future.completeExceptionally(new IOException("Plugin request cancelled"));
            }
        }
        try {
            sendNotification("$/cancel", parameters.toString());
        } catch (IOException error) {
            lastError = error.getMessage(); // why: cancellation must still unblock callers
        }
    }

    public boolean waitFor(long timeoutSeconds) throws InterruptedException {
        if (process == null) {
            return true;
        }
        boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        if (finished) {
            exitCode = process.exitValue();
        }
        return finished;
    }

    /** Closes stdin first so a cooperative plugin exits cleanly, then forces termination. */
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        cancel();
        running = false;
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException error) {
                lastError = error.getMessage();
            }
        }
        if (process != null) {
            try {
                if (!process.waitFor(SHUTDOWN_SECONDS, TimeUnit.SECONDS)) {
                    terminate(process);
                }
                exitCode = process.isAlive() ? -1 : process.exitValue();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                terminate(process);
                exitCode = -1;
            } catch (IllegalThreadStateException error) {
                exitCode = -1;
            }
        }
        joinReader(stdoutThread);
        joinReader(stderrThread);
        pending.clear();
    }

    public void onLine(String line) {
        if (line.length() == 0) {
            return;
        }
        String id = PluginJson.field(line, "id");
        if (id.length() == 0) {
            return;
        }
        CompletableFuture<String> future = pending.remove(id);
        if (future == null) {
            return;
        }
        String error = PluginJson.extractRaw(line, "error");
        if (error.length() > 0 && !"null".equals(error)) {
            String message = PluginJson.field(error, "message");
            if (message.length() == 0) {
                message = error;
            }
            future.completeExceptionally(new IOException("Plugin error: "
                    + ErrorText.safe(message, "server error")));
        } else {
            future.complete(PluginJson.extractRaw(line, "result"));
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

    private void sendRequest(String id, String method, String paramsJson) throws IOException {
        String message = "{\"jsonrpc\":\"2.0\",\"id\":" + id
            + ",\"method\":" + PluginJson.quote(method)
            + ",\"params\":" + paramsJson + "}";
        writeLine(message);
    }

    private void sendNotification(String method, String paramsJson) throws IOException {
        String message = "{\"jsonrpc\":\"2.0\",\"method\":" + PluginJson.quote(method)
            + ",\"params\":" + paramsJson + "}";
        writeLine(message);
    }

    private void writeLine(String message) throws IOException {
        if (message.length() > MAX_REQUEST_CHARS) {
            throw new IOException("Plugin request exceeds the output limit");
        }
        synchronized (writeLock) {
            if (!running || writer == null) {
                throw new IOException("Plugin process is not running");
            }
            writer.write(message);
            writer.newLine();
            writer.flush();
        }
    }

    private static void joinReader(Thread reader) {
        if (reader == null) {
            return;
        }
        try {
            reader.join(2000L);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }
}
