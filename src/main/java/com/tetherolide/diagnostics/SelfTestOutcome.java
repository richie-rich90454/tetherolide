package com.tetherolide.diagnostics;

/** Status and bounded message a check reports; the runner adds the name and timing. */
public final class SelfTestOutcome {

    private final SelfTestStatus status;
    private final String message;

    private SelfTestOutcome(SelfTestStatus statusValue, String messageValue) {
        this.status = statusValue;
        this.message = messageValue == null ? "" : messageValue;
    }

    public static SelfTestOutcome pass(String message) {
        return new SelfTestOutcome(SelfTestStatus.PASS, message);
    }

    public static SelfTestOutcome fail(String message) {
        return new SelfTestOutcome(SelfTestStatus.FAIL, message);
    }

    public static SelfTestOutcome skip(String message) {
        return new SelfTestOutcome(SelfTestStatus.SKIP, message);
    }

    public SelfTestStatus getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }
}
