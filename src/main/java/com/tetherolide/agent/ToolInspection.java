package com.tetherolide.agent;

import com.tetherolide.policy.ErrorText;
import com.tetherolide.tool.ToolResult;

/**
 * Bounded verdict on one tool result. The engine inspects this before choosing
 * the next step instead of trusting only the free-form output text.
 */
public final class ToolInspection {

    public static final int OUTPUT_LIMIT = 32768;
    public static final int MAX_ERROR_LENGTH = 512;

    private final boolean ok;
    private final boolean truncated;
    private final boolean timedOut;
    private final int exitCode;
    private final int outputLength;
    private final String error;

    private ToolInspection(boolean okValue, boolean truncatedValue, boolean timedOutValue,
                           int exitCodeValue, int outputLengthValue, String errorValue) {
        this.ok = okValue;
        this.truncated = truncatedValue;
        this.timedOut = timedOutValue;
        this.exitCode = exitCodeValue;
        this.outputLength = outputLengthValue;
        this.error = errorValue;
    }

    public static ToolInspection inspect(ToolResult result) {
        if (result == null) {
            return new ToolInspection(false, false, false, -1, 0, "tool returned no result");
        }
        String output = result.getOutput() == null ? "" : result.getOutput();
        String data = result.getDataJson() == null ? "{}" : result.getDataJson();
        int exitCode = AgentJson.number(data, "exitCode");
        if (exitCode < 0) {
            exitCode = AgentJson.number(data, "exit_code");
        }
        boolean truncated = output.length() > OUTPUT_LIMIT
            || AgentJson.flag(data, "truncated");
        boolean timedOut = AgentJson.flag(data, "timedOut");
        String error = ErrorText.safe(result.getError(), "tool failed");
        if (error.length() > MAX_ERROR_LENGTH) {
            error = error.substring(0, MAX_ERROR_LENGTH) + "[truncated]";
        }
        return new ToolInspection(result.isOk(), truncated, timedOut, exitCode,
            output.length(), error);
    }

    public boolean isOk() {
        return ok;
    }

    public boolean isTruncated() {
        return truncated;
    }

    public boolean isTimedOut() {
        return timedOut;
    }

    /** Process exit code when the tool reported one, otherwise -1. */
    public int getExitCode() {
        return exitCode;
    }

    public int getOutputLength() {
        return outputLength;
    }

    public String getError() {
        return error;
    }

    /** The failure text to report to the model, including an exit code when present. */
    public String failureText() {
        String text = error.length() > 0 ? error : "tool failed";
        if (exitCode >= 0) {
            text = text + " (exit " + exitCode + ")";
        }
        return text;
    }

    /** Compact event payload; no raw output is included. */
    public String toJson() {
        StringBuilder text = new StringBuilder("{\"ok\":").append(ok);
        text.append(",\"exitCode\":").append(exitCode);
        text.append(",\"truncated\":").append(truncated);
        text.append(",\"timedOut\":").append(timedOut);
        text.append(",\"outputLength\":").append(outputLength);
        if (!ok) {
            text.append(",\"error\":").append(AgentJson.quote(error));
        }
        return text.append('}').toString();
    }
}
