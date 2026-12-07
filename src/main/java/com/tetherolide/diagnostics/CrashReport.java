package com.tetherolide.diagnostics;

import java.nio.file.Path;

/** One crash report file on disk: where it is, when it was written, and what it was about. */
public final class CrashReport {

    private final Path path;
    private final long timeMillis;
    private final String summary;

    public CrashReport(Path pathValue, long timeMillisValue, String summaryValue) {
        this.path = pathValue;
        this.timeMillis = timeMillisValue;
        this.summary = summaryValue == null ? "" : summaryValue;
    }

    public Path getPath() {
        return path;
    }

    public long getTimeMillis() {
        return timeMillis;
    }

    /** Sanitized one-line account of the exception, never the raw message. */
    public String getSummary() {
        return summary;
    }
}
