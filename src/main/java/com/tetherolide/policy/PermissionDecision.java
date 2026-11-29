package com.tetherolide.policy;

/** An recorded permission decision with its justification. */
public class PermissionDecision {

    private final PermissionOutcome outcome;
    private final String reason;
    private final long decidedAt;

    public PermissionDecision(PermissionOutcome outcomeValue, String reasonValue) {
        this.outcome = outcomeValue;
        this.reason = reasonValue;
        this.decidedAt = System.currentTimeMillis();
    }

    public PermissionOutcome getOutcome() {
        return outcome;
    }

    public String getReason() {
        return reason;
    }

    public long getDecidedAt() {
        return decidedAt;
    }
}
