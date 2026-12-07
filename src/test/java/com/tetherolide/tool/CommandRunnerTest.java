package com.tetherolide.tool;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real short-lived processes for monitoring, cancellation, environment and bounds. */
public class CommandRunnerTest {

    @TempDir
    Path workspace;

    private void requireProbe() {
        Assumptions.assumeTrue(ProbeCommand.javaExecutable() != null, "java binary is required");
        Assumptions.assumeTrue(ProbeCommand.classpath() != null, "probe classpath is required");
    }

    private CommandOutput runProbe(CommandOptions options, String... probeArguments) {
        List<String> argv = ProbeCommand.argv(probeArguments);
        return CommandRunner.start(this.workspace, argv, options).await();
    }

    @Test
    public void passesExtraEnvironmentVariable() {
        requireProbe();
        CommandOptions options = new CommandOptions();
        options.setTimeoutSeconds(30);
        options.putEnvironment("TETHEROLIDE_PROBE", "hello-world");
        CommandOutput output = runProbe(options, "env", "TETHEROLIDE_PROBE");
        assertTrue(output.getError().length() == 0, output.getError());
        assertTrue(output.getOutput().contains("hello-world"), output.getOutput());
    }

    @Test
    public void keepsDefaultAllowListEnvironment() {
        requireProbe();
        CommandOptions options = new CommandOptions();
        options.setTimeoutSeconds(30);
        CommandOutput output = runProbe(options, "env", "PATH");
        assertTrue(output.getError().length() == 0, output.getError());
        assertFalse(output.getOutput().contains("<missing>"), output.getOutput());
    }

    @Test
    public void rejectsCredentialLookingEnvironment() {
        requireProbe();
        CommandOptions options = new CommandOptions();
        options.putEnvironment("GITHUB_TOKEN", "not-a-real-token");
        CommandOutput output = runProbe(options, "exit", "0");
        assertTrue(output.getError().contains("credential"), output.getError());
    }

    @Test
    public void rejectsOverridingDefaultEnvironment() {
        requireProbe();
        CommandOptions options = new CommandOptions();
        options.putEnvironment("PATH", this.workspace.toString());
        CommandOutput output = runProbe(options, "exit", "0");
        assertTrue(output.getError().contains("allow-list"), output.getError());
    }

    @Test
    public void rejectsWorkingDirectoryOutsideWorkspace() {
        requireProbe();
        CommandOptions options = new CommandOptions();
        options.setWorkingDirectory("..");
        CommandOutput output = runProbe(options, "exit", "0");
        assertTrue(output.getError().contains("working directory"), output.getError());
    }

    @Test
    public void usesWorkingDirectoryInsideWorkspace() throws Exception {
        requireProbe();
        Path sub = Files.createDirectories(this.workspace.resolve("sub"));
        CommandOptions options = new CommandOptions();
        options.setTimeoutSeconds(30);
        options.setWorkingDirectory("sub");
        CommandOutput output = runProbe(options, "cwd");
        assertTrue(output.getError().length() == 0, output.getError());
        assertTrue(output.getOutput().contains(sub.toRealPath().toString()), output.getOutput());
    }

    @Test
    public void reportsExitCode() {
        requireProbe();
        CommandOptions options = new CommandOptions();
        options.setTimeoutSeconds(30);
        CommandOutput output = runProbe(options, "exit", "7");
        assertEquals(7, output.getExitCode());
        assertFalse(output.isTimedOut());
    }

    @Test
    public void timesOutASleepyChild() {
        requireProbe();
        CommandOptions options = new CommandOptions();
        options.setTimeoutSeconds(1);
        long started = System.nanoTime();
        CommandOutput output = runProbe(options, "sleep", "30000");
        long elapsedMillis = (System.nanoTime() - started) / 1000000L;
        assertTrue(output.isTimedOut(), "expected a timeout");
        assertTrue(elapsedMillis < 20000L, "timeout took " + elapsedMillis + "ms");
    }

    @Test
    public void cancelsARunningCommand() throws Exception {
        requireProbe();
        CommandOptions options = new CommandOptions();
        options.setTimeoutSeconds(60);
        CommandExecution execution = CommandRunner.start(this.workspace,
                ProbeCommand.argv("sleep", "30000"), options);
        Thread.sleep(500L);
        long started = System.nanoTime();
        boolean cancelled = execution.cancel();
        CommandOutput output = execution.await();
        long elapsedMillis = (System.nanoTime() - started) / 1000000L;
        assertTrue(cancelled, "expected a running process to cancel");
        assertTrue(execution.isCancelled());
        assertTrue(output.getError().contains("cancelled"), output.getError());
        assertTrue(elapsedMillis < 20000L, "cancellation took " + elapsedMillis + "ms");
    }

    @Test
    public void capsLargeOutput() {
        requireProbe();
        CommandOptions options = new CommandOptions();
        options.setTimeoutSeconds(30);
        CommandOutput output = runProbe(options, "flood", "400000");
        assertTrue(output.isTruncated(), "expected truncation");
        assertTrue(output.getOutput().length() > 0, "expected some output");
        assertTrue(output.getOutput().length() <= 256 * 1024 + 32,
                "output was not bounded: " + output.getOutput().length());
    }

    @Test
    public void sinkSeesOutputWhileTheCommandRuns() {
        requireProbe();
        CollectingSink sink = new CollectingSink();
        CommandOptions options = new CommandOptions();
        options.setTimeoutSeconds(30);
        options.setSink(sink);
        CommandOutput output = runProbe(options, "first-then-sleep", "2000");
        long finishedNanos = System.nanoTime();
        assertTrue(output.getError().length() == 0, output.getError());
        assertTrue(sink.calls() > 0, "sink was never called");
        assertTrue(sink.text().contains("first"), sink.text());
        assertTrue(sink.firstNanos() < finishedNanos, "sink output arrived only after completion");
    }
}
