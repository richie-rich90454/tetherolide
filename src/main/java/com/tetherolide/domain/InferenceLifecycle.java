package com.tetherolide.domain;

/**
 * Lifecycle states for one inference request.
 *
 * <p>The states are deliberately small: a request is created, runs, and then ends in
 * exactly one terminal state. Transitions are validated so a late stream event can
 * never revive a finished request.</p>
 */
public enum InferenceLifecycle {
    CREATED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED;

    /** True once the request can no longer change state. */
    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }

    /** Validates one transition; terminal states never move again. */
    public boolean canTransitionTo(InferenceLifecycle next) {
        if (next == null || next == this) {
            return false;
        }
        if (isTerminal()) {
            return false;
        }
        if (this == CREATED) {
            return next == RUNNING || next == FAILED || next == CANCELLED;
        }
        return next == COMPLETED || next == FAILED || next == CANCELLED;
    }
}
