package com.tetherolide.failure;

import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.StreamListener;

/** ChatStreamListener-style collector that stays bounded when a stream misbehaves. */
public final class FailureCollector implements StreamListener {

    private final int capacity;
    private final StringBuilder text = new StringBuilder();
    private volatile String error;
    private volatile String finishReason;
    private volatile boolean complete;
    private volatile int chunks;
    private volatile int dropped;

    public FailureCollector() {
        this(8192);
    }

    public FailureCollector(int limit) {
        this.capacity = limit;
    }

    public void onChunk(InferenceChunk chunk) {
        if (chunk == null) {
            return;
        }
        this.chunks++;
        String type = chunk.getType();
        if (InferenceChunk.DELTA.equals(type)) {
            append(chunk.getText());
        } else if (InferenceChunk.ERROR.equals(type)) {
            this.error = chunk.getText();
            this.complete = true;
        } else if (InferenceChunk.DONE.equals(type)) {
            this.finishReason = chunk.getFinishReason();
            this.complete = true;
        }
    }

    public void onError(Throwable failure) {
        this.error = failure == null ? "Unknown error" : failure.getMessage();
        this.complete = true;
    }

    public void onComplete() {
        this.complete = true;
    }

    private void append(String value) {
        if (value == null) {
            return;
        }
        int room = this.capacity - this.text.length();
        if (room <= 0) {
            this.dropped += value.length();
            return;
        }
        int keep = Math.min(room, value.length());
        this.text.append(value, 0, keep);
        this.dropped += value.length() - keep;
    }

    public String getText() {
        return this.text.toString();
    }

    public String getError() {
        return this.error;
    }

    public String getFinishReason() {
        return this.finishReason;
    }

    public boolean isComplete() {
        return this.complete;
    }

    public int getChunks() {
        return this.chunks;
    }

    public int getDropped() {
        return this.dropped;
    }
}
