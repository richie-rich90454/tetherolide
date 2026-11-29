package com.tetherolide.harness;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Headless CLI adapter for Claude Code with bounded output and explicit arguments. */
public class ClaudeCodeHarnessAdapter implements HarnessAdapter {

    private final String executable;
    private final Map<String, Process> active = new HashMap<String, Process>();

    public ClaudeCodeHarnessAdapter(String executableValue) {
        this.executable = executableValue;
    }

    public HarnessDescriptor descriptor() {
        HarnessDescriptor descriptor = new HarnessDescriptor();
        descriptor.setId("claude-code");
        descriptor.setDisplayName("Claude Code CLI");
        descriptor.setVersion("headless-cli");
        descriptor.setExperimental(false);
        descriptor.setAvailable(!executable.isEmpty());
        return descriptor;
    }

    public String createSession(String workspace) throws Exception {
        return workspace;
    }

    public void submit(String sessionId, String prompt, HarnessListener listener) throws Exception {
        ArrayList<String> command = new ArrayList<String>();
        command.add(executable);
        command.add("-p");
        command.add(prompt);
        command.add("--output-format");
        command.add("json");
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(new File(sessionId));
        final Process process = builder.start();
        active.put(sessionId, process);
        BufferedReader reader = new BufferedReader(new InputStreamReader(
            process.getInputStream(), StandardCharsets.UTF_8));
        StringBuilder output = new StringBuilder();
        String line = reader.readLine();
        while (line != null && output.length() < 262144) {
            output.append(line).append('\n');
            listener.onEvent("stdout", line);
            line = reader.readLine();
        }
        boolean finished = process.waitFor(600, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            listener.onError("Claude Code timed out");
            return;
        }
        active.remove(sessionId);
        if (process.exitValue() != 0) {
            listener.onError("Claude Code exited with code " + process.exitValue());
            return;
        }
        listener.onComplete(output.toString());
    }

    public void cancel(String sessionId) throws Exception {
        Process process = active.get(sessionId);
        if (process != null) {
            process.destroy();
        }
    }

    public void terminate(String sessionId) throws Exception {
        cancel(sessionId);
    }
}
