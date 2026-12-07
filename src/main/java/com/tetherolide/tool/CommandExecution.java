package com.tetherolide.tool;

import java.util.concurrent.TimeUnit;

/**
 * Handle to one running command. {@link #await()} keeps the synchronous tool
 * contract while {@link #cancel()} may be called from another thread.
 */
public final class CommandExecution {

    private final Object lock;
    private final Process process;
    private final OutputDrainer standardOutput;
    private final OutputDrainer standardError;
    private final CommandOutput failed;
    private final long timeoutSeconds;
    private volatile boolean cancelled;
    private volatile boolean finished;
    private CommandOutput result;

    CommandExecution(Process processValue, OutputDrainer standardOutputValue,
            OutputDrainer standardErrorValue, long timeoutSecondsValue) {
        this.lock = new Object();
        this.process = processValue;
        this.standardOutput = standardOutputValue;
        this.standardError = standardErrorValue;
        this.failed = null;
        this.timeoutSeconds = timeoutSecondsValue;
    }

    private CommandExecution(CommandOutput failure, long timeoutSecondsValue) {
        this.lock = new Object();
        this.process = null;
        this.standardOutput = null;
        this.standardError = null;
        this.failed = failure;
        this.timeoutSeconds = timeoutSecondsValue;
    }

    static CommandExecution failed(String message, long timeoutSecondsValue) {
        CommandOutput failure = new CommandOutput();
        failure.setError(message);
        return new CommandExecution(failure, timeoutSecondsValue);
    }

    public boolean isRunning() {
        return this.process != null && !this.finished && this.process.isAlive();
    }

    public boolean isCancelled() {
        return this.cancelled;
    }

    /** Kills descendants first, then the process. Returns false if nothing was running. */
    public boolean cancel() {
        if (this.process == null || this.finished) {
            return false;
        }
        this.cancelled = true;
        CommandRunner.terminate(this.process);
        return true;
    }

    public CommandOutput await() {
        return await(this.timeoutSeconds);
    }

    /** Waits for completion, terminating the process on timeout or interrupt. */
    public CommandOutput await(long timeoutSecondsValue) {
        if (this.failed != null) {
            return this.failed;
        }
        synchronized (this.lock) {
            if (this.result != null) {
                return this.result;
            }
            CommandOutput output = new CommandOutput();
            boolean finishedInTime = false;
            try {
                finishedInTime = this.process.waitFor(CommandRunner.boundTimeout(timeoutSecondsValue),
                        TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                output.setError("process wait was interrupted");
            }
            if (!finishedInTime) {
                output.setTimedOut(true);
                CommandRunner.terminate(this.process);
            } else {
                output.setExitCode(this.process.exitValue());
            }
            join(this.standardOutput);
            join(this.standardError);

            String text = this.standardOutput.text();
            String errors = this.standardError.text();
            if (errors.length() > 0) {
                text = text.length() == 0 ? errors : text + "\n" + errors;
            }
            if (this.standardOutput.isTruncated() || this.standardError.isTruncated()) {
                output.setTruncated(true);
                text = text + "\n[output truncated]";
            }
            output.setOutput(text);
            if (this.cancelled && output.getError().length() == 0) {
                output.setError("command was cancelled");
            }
            this.finished = true;
            this.result = output;
            return output;
        }
    }

    private static void join(OutputDrainer drainer) {
        try {
            drainer.join(5000L);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }
}
