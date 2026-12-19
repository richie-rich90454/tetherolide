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
        if (next == null || this == next) {
            return false;
        }
        // A live run can always be failed or cancelled, so failure handling never
        // depends on the exact state it started from. Terminal states stay terminal.
        if (next == FAILED || next == CANCELLED) {
            return !isTerminal();
        }
        if (isTerminal()) {
            return false;
        }
        return allowsFrom(next);
    }

    private boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }

    private boolean allowsFrom(AgentState next) {
        switch (this) {
            case CREATED:
                return oneOf(next, QUEUED, CANCELLED);
            case QUEUED:
                return oneOf(next, PLANNING, PAUSED, CANCELLED);
            case PLANNING:
                return oneOf(next, WAITING_FOR_MODEL, WAITING_FOR_APPROVAL,
                        PAUSED, FAILED, CANCELLED);
            case WAITING_FOR_MODEL:
                return oneOf(next, EXECUTING, WAITING_FOR_APPROVAL, COMPLETED,
                        FAILED, PAUSED, CANCELLED);
            case WAITING_FOR_APPROVAL:
                // A denied approval returns the loop to the model instead of trapping it.
                return oneOf(next, WAITING_FOR_MODEL, EXECUTING, COMPLETED, PAUSED);
            case EXECUTING:
                return oneOf(next, WAITING_FOR_MODEL, WAITING_FOR_APPROVAL,
                        COMPLETED, FAILED, PAUSED, CANCELLED);
            default:
                return oneOf(next, QUEUED, EXECUTING, CANCELLED);
        }
    }

    private static boolean oneOf(AgentState next, AgentState... allowed) {
        for (int index = 0; index < allowed.length; index++) {
            if (next == allowed[index]) {
                return true;
            }
        }
        return false;
    }
}
