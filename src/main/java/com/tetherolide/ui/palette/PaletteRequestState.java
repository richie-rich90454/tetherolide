package com.tetherolide.ui.palette;

/** Tracks the newest background request so older results can be discarded. */
public final class PaletteRequestState {

    private int latest;
    private boolean loading;

    /** Starts a request and returns its id; earlier ids become stale. */
    public synchronized int begin() {
        latest++;
        loading = true;
        return latest;
    }

    /** Accepts a result only if no newer request has started since. */
    public synchronized boolean accept(int requestId) {
        if (requestId != latest) {
            return false;
        }
        loading = false;
        return true;
    }

    /** Invalidates every in-flight request, for example when the palette closes. */
    public synchronized void cancel() {
        latest++;
        loading = false;
    }

    public synchronized boolean isLoading() {
        return loading;
    }

    public synchronized int current() {
        return latest;
    }
}
