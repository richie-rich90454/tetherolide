package com.tetherolide.tool;

/** Bounded sink that records the first chunk time and the text seen so far. */
final class CollectingSink implements OutputSink {

    private static final int MAX_CHARS = 4096;

    private final StringBuilder text;
    private long firstNanos;
    private int calls;

    CollectingSink() {
        this.text = new StringBuilder();
        this.firstNanos = -1L;
    }

    public void onOutput(boolean standardError, String chunk) {
        synchronized (this) {
            if (this.firstNanos < 0) {
                this.firstNanos = System.nanoTime();
            }
            this.calls = this.calls + 1;
            int room = MAX_CHARS - this.text.length();
            if (room > 0) {
                this.text.append(chunk, 0, Math.min(chunk.length(), room));
            }
        }
    }

    synchronized String text() {
        return this.text.toString();
    }

    synchronized long firstNanos() {
        return this.firstNanos;
    }

    synchronized int calls() {
        return this.calls;
    }
}
