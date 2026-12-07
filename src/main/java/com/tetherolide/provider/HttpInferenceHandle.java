package com.tetherolide.provider;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Future;

/** Cancels the worker future and exposes a flag the parsing loops check. */
public final class HttpInferenceHandle implements InferenceHandle {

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
        listener.onError(error);
    }

    public void cancel() {
        Future<?> current;
        InputStream stream;
        synchronized (this) {
            cancelled = true;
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
    }
}
