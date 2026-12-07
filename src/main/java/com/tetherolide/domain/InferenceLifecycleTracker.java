package com.tetherolide.domain;

/**
 * Thread-safe holder for one inference lifecycle state and the reason for the last
 * accepted transition. Rejected transitions leave state and reason untouched.
 */
public final class InferenceLifecycleTracker {

    private InferenceLifecycle state;
    private String reason;

    public InferenceLifecycleTracker() {
        this.state = InferenceLifecycle.CREATED;
        this.reason = "";
    }

    /** Applies the transition when valid and records the reason. */
    public synchronized boolean transitionTo(InferenceLifecycle next, String reasonValue) {
        if (!state.canTransitionTo(next)) {
            return false;
        }
        this.state = next;
        this.reason = reasonValue == null ? "" : reasonValue;
        return true;
    }

    public synchronized InferenceLifecycle getState() {
        return state;
    }

    public synchronized String getReason() {
        return reason;
    }

    public synchronized boolean isTerminal() {
        return state.isTerminal();
    }
}
