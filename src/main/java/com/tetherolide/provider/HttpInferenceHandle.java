package com.tetherolide.provider;

import java.util.concurrent.Future;

/** Cancels the worker future and exposes a flag the parsing loops check. */
public final class HttpInferenceHandle implements InferenceHandle {

    private volatile Future<?> worker;
    private volatile boolean cancelled;
    private volatile boolean done;

    public HttpInferenceHandle() {
    }

    synchronized void setWorker(Future<?> value) {
        this.worker = value;
        if (cancelled) {
            value.cancel(true);
        }
    }

    public void cancel() {
        Future<?> current;
        synchronized (this) {
            cancelled = true;
            current = worker;
        }
        // HttpRequest cannot be cancelled; interrupt the worker and stop in the loop.
        if (current != null) {
            current.cancel(true);
        }
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public boolean isDone() {
        return done || cancelled || (worker != null && worker.isDone());
    }

    public boolean isCancellationRequested() {
        return cancelled;
    }

    void markDone() {
        done = true;
    }
}
