package com.tetherolide.harness;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Exercises the Claude Code CLI adapter through a generated fake executable. */
public class ClaudeCodeHarnessAdapterTest {

    @Test
    public void createSessionReturnsWorkspaceAndReportsAvailability() throws Exception {
        Path workspace = Files.createTempDirectory("claude-workspace-");
        ClaudeCodeHarnessAdapter adapter = new ClaudeCodeHarnessAdapter("not-installed");
        HarnessDescriptor descriptor = adapter.descriptor();
        Assertions.assertEquals("claude-code", descriptor.getId());
        Assertions.assertTrue(descriptor.isAvailable());
        Assertions.assertEquals(workspace.toString(), adapter.createSession(workspace.toString()));
        Assertions.assertFalse(new ClaudeCodeHarnessAdapter("").descriptor().isAvailable());
    }

    @Test
    public void submitCapturesJsonLinesAndCompletes() throws Exception {
        Path workspace = Files.createTempDirectory("claude-workspace-");
        Path root = Files.createTempDirectory("claude-script-");
        ClaudeCodeHarnessAdapter adapter = new ClaudeCodeHarnessAdapter(executable(root));
        RecordingListener listener = new RecordingListener();
        adapter.submit(workspace.toString(), "hello", listener);
        Assertions.assertTrue(listener.errors.isEmpty());
        Assertions.assertEquals(2, listener.events.size());
        Assertions.assertTrue(listener.completeOutput.contains("\"type\":\"assistant\""));
        Assertions.assertTrue(listener.completeOutput.contains("\"type\":\"result\""));
        Assertions.assertTrue(listener.completeOutput.contains("hello"));
    }

    @Test
    public void nonzeroExitCodeBecomesError() throws Exception {
        Path workspace = Files.createTempDirectory("claude-workspace-");
        Path root = Files.createTempDirectory("claude-script-");
        ClaudeCodeHarnessAdapter adapter = new ClaudeCodeHarnessAdapter(executable(root));
        RecordingListener listener = new RecordingListener();
        adapter.submit(workspace.toString(), "exit-error", listener);
        Assertions.assertEquals("", listener.completeOutput);
        Assertions.assertEquals(1, listener.errors.size());
        Assertions.assertTrue(listener.errors.get(0).contains("exited with code 7"),
            listener.errors.get(0));
    }

    @Test
    public void cancelStopsRunningProcessAndReportsError() throws Exception {
        Path workspace = Files.createTempDirectory("claude-workspace-");
        Path root = Files.createTempDirectory("claude-script-");
        final ClaudeCodeHarnessAdapter adapter = new ClaudeCodeHarnessAdapter(executable(root));
        final String session = workspace.toString();
        final RecordingListener listener = new RecordingListener();
        final CancelTask canceller = new CancelTask(adapter, session, listener.started);
        Thread thread = new Thread(canceller);
        thread.start();
        long started = System.currentTimeMillis();
        adapter.submit(session, "hang", listener);
        thread.join(5000);
        long elapsed = System.currentTimeMillis() - started;
        Assertions.assertNull(canceller.failure);
        Assertions.assertTrue(elapsed < 2500,
            "submit did not stop the child process promptly after cancellation: " + elapsed);
        Assertions.assertFalse(listener.errors.isEmpty());
        Assertions.assertEquals("Claude Code cancelled", listener.errors.get(0),
            listener.errors.get(0));
        Assertions.assertEquals("", listener.completeOutput);
    }

    @Test
    public void outputIsBounded() throws Exception {
        Path workspace = Files.createTempDirectory("claude-workspace-");
        Path root = Files.createTempDirectory("claude-script-");
        ClaudeCodeHarnessAdapter adapter = new ClaudeCodeHarnessAdapter(executable(root));
        RecordingListener listener = new RecordingListener();
        adapter.submit(workspace.toString(), "lots", listener);
        Assertions.assertTrue(listener.errors.isEmpty());
        Assertions.assertTrue(listener.completeOutput.length() >= 262144);
        Assertions.assertTrue(listener.completeOutput.length() <= 262200);
    }

    private static String executable(Path root) throws IOException {
        // The adapter passes its own flags, so the script forwards them to the fake main.
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("java.class.path");
        String script;
        Path file;
        if (File.separatorChar == '\\') {
            file = root.resolve("fake-claude.cmd");
            script = "@echo off\r\n"
                + "\"" + java + "\" -cp \"" + classpath + "\" "
                + "com.tetherolide.harness.FakeClaudeMain %*\r\n";
        } else {
            file = root.resolve("fake-claude.sh");
            script = "#!/bin/sh\n"
                + "\"" + java + "\" -cp \"" + classpath + "\" "
                + "com.tetherolide.harness.FakeClaudeMain \"$@\"\n";
        }
        Files.write(file, script.getBytes(StandardCharsets.UTF_8));
        file.toFile().setExecutable(true);
        return file.toAbsolutePath().toString();
    }

    private static final class RecordingListener implements HarnessListener {

        final ArrayList<String> events = new ArrayList<String>();
        final ArrayList<String> errors = new ArrayList<String>();
        final CountDownLatch started = new CountDownLatch(1);
        String completeOutput = "";

        public void onEvent(String method, String payloadJson) {
            events.add(method);
            started.countDown();
        }

        public void onError(String message) {
            errors.add(message);
        }

        public void onComplete(String reason) {
            this.completeOutput = reason;
        }
    }

    private static final class CancelTask implements Runnable {

        private final ClaudeCodeHarnessAdapter adapter;
        private final String session;
        private final CountDownLatch started;
        String failure;

        CancelTask(ClaudeCodeHarnessAdapter adapterValue, String sessionValue,
                   CountDownLatch latch) {
            this.adapter = adapterValue;
            this.session = sessionValue;
            this.started = latch;
        }

        public void run() {
            try {
                started.await(2, TimeUnit.SECONDS);
                adapter.cancel(session);
            } catch (Exception error) {
                failure = error.getMessage();
            }
        }
    }
}
