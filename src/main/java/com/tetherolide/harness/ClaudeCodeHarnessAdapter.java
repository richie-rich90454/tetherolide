package com.tetherolide.harness;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.TimeUnit;

/** Headless CLI adapter for Claude Code with bounded output and explicit arguments. */
public class ClaudeCodeHarnessAdapter implements HarnessAdapter, HarnessPolicyAware {

    private static final int MAX_OUTPUT_CHARACTERS = 262144;
    private static final int MAX_GATED_COMMAND_CHARS = 4096;
    private static final long TIMEOUT_SECONDS = 600L;
    private static final long POLL_MILLIS = 200L;
    private final String executable;
    private final Map<String, Process> active = new ConcurrentHashMap<String, Process>();
    private final Set<String> cancelled = ConcurrentHashMap.newKeySet();
    private final HarnessGuard guard = new HarnessGuard("claude-code");

    public ClaudeCodeHarnessAdapter(String executableValue) {
        this.executable = executableValue;
    }

    public void setPermissionGate(HarnessPermissionGate gate) {
        guard.setPermissionGate(gate);
    }

    public void setResourceMonitor(HarnessResourceMonitor monitor) {
        guard.setResourceMonitor(monitor);
    }

    public HarnessDescriptor descriptor() {
        HarnessDescriptor descriptor = new HarnessDescriptor();
        descriptor.setId("claude-code");
        descriptor.setDisplayName("Claude Code CLI");
        descriptor.setVersion("headless-cli");
        descriptor.setExperimental(false);
        descriptor.setAvailable(!executable.isEmpty());
        descriptor.setStreaming(Boolean.TRUE);
        descriptor.setTools(Boolean.TRUE);
        descriptor.setApprovals(Boolean.FALSE);
        descriptor.setArtifacts(Boolean.FALSE);
        descriptor.setSessions(Boolean.TRUE);
        descriptor.setStructuredEvents(Boolean.TRUE);
        return descriptor;
    }

    public String createSession(String workspace) throws Exception {
        return workspace;
    }

    public void submit(String sessionId, String prompt, HarnessListener listener) throws Exception {
        if (!permitted(sessionId, prompt, listener)) {
            return;
        }
        ProcessBuilder builder = new ProcessBuilder(command(prompt));
        builder.directory(new File(sessionId));
        builder.redirectErrorStream(true);
        copyAllowedEnvironment(builder.environment());
        final Process process = builder.start();
        if (active.putIfAbsent(sessionId, process) != null) {
            stopProcess(process);
            throw new IllegalStateException("Claude Code session is already running");
        }
        guard.start(sessionId, new HarnessBudgetControl(this, listener));
        final StringBuilder output = new StringBuilder();
        final AtomicReference<IOException> outputFailure = new AtomicReference<IOException>();
        Thread outputReader = outputReader(process, sessionId, output, outputFailure, listener);
        outputReader.setDaemon(true);
        try {
            outputReader.start();
            if (!awaitProcess(process, outputReader, sessionId, listener)) {
                return;
            }
            reportOutcome(process, outputReader, output, outputFailure, sessionId, listener);
        } finally {
            guard.stop(sessionId);
            active.remove(sessionId, process);
            cancelled.remove(sessionId);
            if (process.isAlive()) {
                stopProcess(process);
            }
        }
    }

    private boolean permitted(String sessionId, String prompt, HarnessListener listener) {
        HarnessPermissionRequest request = new HarnessPermissionRequest();
        request.setHarnessId("claude-code");
        request.setSessionId(sessionId);
        request.setWorkspace(sessionId);
        request.setTool(executable);
        request.setOperation("execute");
        request.setCommand(gatedCommand(prompt));
        HarnessPermissionDecision decision = guard.checkRequest(request);
        if (!decision.isAllowed()) {
            listener.onError("Harness permission refused: " + decision.getReason());
            return false;
        }
        return true;
    }

    private ArrayList<String> command(String prompt) {
        ArrayList<String> command = new ArrayList<String>();
        command.add(executable);
        command.add("-p");
        command.add(prompt);
        command.add("--output-format");
        command.add("json");
        return command;
    }

    private Thread outputReader(final Process process, final String sessionId,
            final StringBuilder output, final AtomicReference<IOException> outputFailure,
            final HarnessListener listener) {
        return new Thread(new Runnable() {
            public void run() {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line = reader.readLine();
                    while (line != null) {
                        synchronized (output) {
                            if (output.length() < MAX_OUTPUT_CHARACTERS) {
                                output.append(line).append('\n');
                            }
                        }
                        guard.recordEvent(sessionId, line);
                        listener.onEvent("stdout", line);
                        line = reader.readLine();
                    }
                } catch (IOException error) {
                    outputFailure.set(error);
                }
            }
        }, "claude-code-output");
    }

    /** Waits for exit, draining the reader; returns false after reporting a timeout. */
    private boolean awaitProcess(Process process, Thread outputReader, String sessionId,
            HarnessListener listener) throws InterruptedException {
        boolean finished = false;
        long deadline = System.currentTimeMillis() + TIMEOUT_SECONDS * 1000L;
        while (!finished && System.currentTimeMillis() < deadline) {
            finished = process.waitFor(POLL_MILLIS, TimeUnit.MILLISECONDS);
            guard.recordCpu(sessionId, processCpuMillis(process));
        }
        if (!finished) {
            stopProcess(process);
            drain(outputReader, process);
            listener.onError("Claude Code timed out");
            return false;
        }
        drain(outputReader, process);
        return true;
    }

    private static void drain(Thread outputReader, Process process) throws InterruptedException {
        outputReader.join(1000L);
        if (outputReader.isAlive()) {
            closeQuietly(process.getInputStream());
            outputReader.join(1000L);
        }
    }

    private void reportOutcome(Process process, Thread outputReader, StringBuilder output,
            AtomicReference<IOException> outputFailure, String sessionId,
            HarnessListener listener) {
        if (cancelled.remove(sessionId)) {
            listener.onError("Claude Code cancelled");
            return;
        }
        if (outputReader.isAlive()) {
            listener.onError("Claude Code output did not close after process exit");
            return;
        }
        IOException error = outputFailure.get();
        if (error != null) {
            listener.onError("Claude Code output failed: " + error.getMessage());
            return;
        }
        if (process.exitValue() != 0) {
            listener.onError("Claude Code exited with code " + process.exitValue());
            return;
        }
        synchronized (output) {
            listener.onComplete(output.toString());
        }
    }

    private String gatedCommand(String prompt) {
        String text = executable + " " + (prompt == null ? "" : prompt);
        return text.length() > MAX_GATED_COMMAND_CHARS
            ? text.substring(0, MAX_GATED_COMMAND_CHARS) : text;
    }

    private static long processCpuMillis(Process process) {
        Optional<Duration> cpu = process.toHandle().info().totalCpuDuration();
        return cpu.isPresent() ? cpu.get().toMillis() : 0L;
    }

    public void cancel(String sessionId) throws Exception {
        Process process = active.get(sessionId);
        if (process != null && process.isAlive()) {
            cancelled.add(sessionId);
            stopProcess(process);
        }
    }

    public void terminate(String sessionId) throws Exception {
        cancel(sessionId);
    }

    private static void stopProcess(Process process) {
        ArrayList<ProcessHandle> descendants = new ArrayList<ProcessHandle>();
        Iterator<ProcessHandle> handles = process.toHandle().descendants().iterator();
        while (handles.hasNext()) {
            descendants.add(handles.next());
        }
        Collections.reverse(descendants);
        for (ProcessHandle descendant : descendants) {
            descendant.destroy();
        }
        process.destroy();
        try {
            if (!process.waitFor(1L, TimeUnit.SECONDS)) {
                for (ProcessHandle descendant : descendants) {
                    if (descendant.isAlive()) {
                        descendant.destroyForcibly();
                    }
                }
                process.destroyForcibly();
                process.waitFor(1L, TimeUnit.SECONDS);
            }
            for (ProcessHandle descendant : descendants) {
                if (descendant.isAlive()) {
                    descendant.destroyForcibly();
                }
            }
        } catch (InterruptedException interrupted) {
            for (ProcessHandle descendant : descendants) {
                if (descendant.isAlive()) {
                    descendant.destroyForcibly();
                }
            }
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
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

    private static void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
            // The process has exited; closing its stream only unblocks the reader thread.
        }
    }
}
