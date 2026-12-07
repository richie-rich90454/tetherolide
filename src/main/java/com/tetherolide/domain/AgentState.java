package com.tetherolide.domain;

/** Valid lifecycle states and transitions for a native agent run. */
public enum AgentState {
    CREATED,
    QUEUED,
    PLANNING,
    WAITING_FOR_MODEL,
    WAITING_FOR_APPROVAL,
    EXECUTING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED;

    public boolean canTransitionTo(AgentState next) {
        if (next == null) {
            return false;
        }
        if (this == next) {
            return false;
        }
        // A live run can always be failed or cancelled, so failure handling never
        // depends on the exact state it started from. Terminal states stay terminal.
        if (next == FAILED || next == CANCELLED) {
            return this != COMPLETED && this != FAILED && this != CANCELLED;
        }
        if (this == COMPLETED || this == FAILED || this == CANCELLED) {
            return false;
        }
        if (this == CREATED) {
            return next == QUEUED || next == CANCELLED;
        }
        if (this == QUEUED) {
            return next == PLANNING || next == PAUSED || next == CANCELLED;
        }
        if (this == PLANNING) {
            return next == WAITING_FOR_MODEL || next == WAITING_FOR_APPROVAL
                || next == PAUSED || next == FAILED || next == CANCELLED;
        }
        if (this == WAITING_FOR_MODEL) {
            return next == EXECUTING || next == WAITING_FOR_APPROVAL || next == COMPLETED
                || next == FAILED || next == PAUSED || next == CANCELLED;
        }
        if (this == WAITING_FOR_APPROVAL) {
            // A denied approval returns the loop to the model instead of trapping it.
            return next == WAITING_FOR_MODEL || next == EXECUTING || next == COMPLETED
                || next == PAUSED;
        }
        if (this == EXECUTING) {
            return next == WAITING_FOR_MODEL || next == WAITING_FOR_APPROVAL
                || next == COMPLETED || next == FAILED || next == PAUSED || next == CANCELLED;
        }
        return next == QUEUED || next == EXECUTING || next == CANCELLED;
    }
}
