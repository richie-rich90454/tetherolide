package com.tetherolide.provider;

import com.tetherolide.domain.InferenceLifecycle;

/** Explicit cancellation and lifecycle control for one inference request. */
public interface InferenceHandle {

    void cancel();

    boolean isCancelled();

    boolean isDone();

    /**
     * Current lifecycle state derived from the existing flags.
     *
     * <p>This is a default method so every existing handle implementation keeps
     * compiling without changes. A handle that tracks richer state can override it.</p>
     */
    default InferenceLifecycle lifecycle() {
        if (isCancelled()) {
            return InferenceLifecycle.CANCELLED;
        }
        if (isDone()) {
            return InferenceLifecycle.COMPLETED;
        }
        return InferenceLifecycle.RUNNING;
    }

    /** Human-readable detail for the current lifecycle state; empty when none. */
    default String lifecycleReason() {
        return "";
    }
}
