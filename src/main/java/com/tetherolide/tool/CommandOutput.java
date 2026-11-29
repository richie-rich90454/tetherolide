package com.tetherolide.tool;

/** Result of one bounded process execution. */
public final class CommandOutput {

    private int exitCode;
    private String output;
    private String error;
    private boolean timedOut;
    private boolean truncated;

    public CommandOutput() {
        this.output = "";
        this.error = "";
    }

    public int getExitCode() {
        return this.exitCode;
    }

    public void setExitCode(int value) {
        this.exitCode = value;
    }

    public String getOutput() {
        return this.output;
    }

    public void setOutput(String value) {
        this.output = value;
    }

    public String getError() {
        return this.error;
    }

    public void setError(String value) {
        this.error = value;
    }

    public boolean isTimedOut() {
        return this.timedOut;
    }

    public void setTimedOut(boolean value) {
        this.timedOut = value;
    }

    public boolean isTruncated() {
        return this.truncated;
    }

    public void setTruncated(boolean value) {
        this.truncated = value;
    }
}
