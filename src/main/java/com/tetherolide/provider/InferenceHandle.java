package com.tetherolide.provider;

/** Explicit cancellation and lifecycle control for one inference request. */
public interface InferenceHandle {

    void cancel();

    boolean isCancelled();

    boolean isDone();
}
