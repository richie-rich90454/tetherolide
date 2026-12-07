package com.tetherolide.harness;

/** Result of consulting the permission gate for one harness action. */
public final class HarnessPermissionDecision {

    public static final String OUTCOME_ALLOW = "allow";
    public static final String OUTCOME_ASK = "ask";
    public static final String OUTCOME_DENY = "deny";

    private final String outcome;
    private final String reason;
    private final String policyOutcome;

    public HarnessPermissionDecision(String outcomeValue, String reasonValue,
            String policyOutcomeValue) {
        this.outcome = outcomeValue == null ? OUTCOME_DENY : outcomeValue;
        this.reason = reasonValue == null ? "" : reasonValue;
        this.policyOutcome = policyOutcomeValue == null ? "" : policyOutcomeValue;
    }

    public static HarnessPermissionDecision allow(String reason) {
        return new HarnessPermissionDecision(OUTCOME_ALLOW, reason, "");
    }

    public static HarnessPermissionDecision ask(String reason) {
        return new HarnessPermissionDecision(OUTCOME_ASK, reason, "ASK");
    }

    public static HarnessPermissionDecision deny(String reason) {
        return new HarnessPermissionDecision(OUTCOME_DENY, reason, "DENY");
    }

    public String getOutcome() {
        return outcome;
    }

    public String getReason() {
        return reason;
    }

    /** Outcome reported by the underlying policy engine, empty when none ran. */
    public String getPolicyOutcome() {
        return policyOutcome;
    }

    public boolean isAllowed() {
        return OUTCOME_ALLOW.equals(outcome);
    }

    public boolean isAsk() {
        return OUTCOME_ASK.equals(outcome);
    }

    public boolean isDenied() {
        return OUTCOME_DENY.equals(outcome);
    }
}
