package com.tetherolide.provider;

import com.tetherolide.domain.InferenceLifecycle;
import com.tetherolide.domain.InferenceLifecycleTracker;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Future;

/**
 * Cancels the worker future, exposes a flag the parsing loops check, and tracks the
 * request lifecycle so a caller can tell created, running and terminal states apart.
 */
public final class HttpInferenceHandle implements InferenceHandle {

    private final InferenceLifecycleTracker tracker = new InferenceLifecycleTracker();

    private volatile Future<?> worker;
    private volatile InputStream responseStream;
    private volatile boolean cancelled;
    private volatile boolean done;

    public HttpInferenceHandle() {
    }

    synchronized void setWorker(Future<?> value) {
        this.worker = value;
        if (cancelled) {
            value.cancel(true);
        } else {
            tracker.transitionTo(InferenceLifecycle.RUNNING, "request started");
        }
    }

    /** Retains the response body so cancel() can close it and unblock a stalled read. */
    void setResponseStream(InputStream value) {
        InputStream toClose = null;
        synchronized (this) {
            this.responseStream = value;
            if (cancelled) {
                toClose = value;
            }
        }
        closeQuietly(toClose);
    }

    void clearResponseStream(InputStream value) {
        synchronized (this) {
            if (this.responseStream == value) {
                this.responseStream = null;
            }
        }
    }

    /** Marks the request finished and reports a failure that happened before it started. */
    void failNow(Throwable error, StreamListener listener) {
        done = true;
        tracker.transitionTo(InferenceLifecycle.FAILED, describe(error));
        listener.onError(error);
    }

    public void cancel() {
        Future<?> current;
        InputStream stream;
        synchronized (this) {
            cancelled = true;
            // Idempotent: a second cancel is rejected by the tracker and keeps the reason.
            tracker.transitionTo(InferenceLifecycle.CANCELLED, "cancelled by caller");
            current = worker;
            stream = responseStream;
        }
        // A blocking socket read ignores interrupts, so close the body first.
        closeQuietly(stream);
        if (current != null) {
            current.cancel(true);
        }
    }

    private static void closeQuietly(InputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (IOException ignored) {
            // The worker also closes the stream; a second close must not break cancel().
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
        tracker.transitionTo(InferenceLifecycle.COMPLETED, "response finished");
    }

    /** Records a terminal failure; ignored once the request already ended. */
    void markFailed(Throwable error) {
        tracker.transitionTo(InferenceLifecycle.FAILED, describe(error));
    }

    public InferenceLifecycle lifecycle() {
        return tracker.getState();
    }

    public String lifecycleReason() {
        return tracker.getReason();
    }

    private static String describe(Throwable error) {
        // Why: provider messages can echo a prompt or a credential, so only the type leaks.
        return error == null ? "failed" : "failed: " + error.getClass().getSimpleName();
    }
}
