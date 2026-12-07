package com.tetherolide.diagnostics;

/** One finished check: its name, status, bounded message and elapsed milliseconds. */
public final class SelfTestResult {

    private final String name;
    private final SelfTestStatus status;
    private final String message;
    private final long elapsedMillis;

    public SelfTestResult(String nameValue, SelfTestStatus statusValue,
                          String messageValue, long elapsedMillisValue) {
        this.name = nameValue == null ? "unnamed check" : nameValue;
        this.status = statusValue;
        this.message = messageValue == null ? "" : messageValue;
        this.elapsedMillis = elapsedMillisValue;
    }

    public String getName() {
        return name;
    }

    public SelfTestStatus getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }

    public long getElapsedMillis() {
        return elapsedMillis;
    }
}
