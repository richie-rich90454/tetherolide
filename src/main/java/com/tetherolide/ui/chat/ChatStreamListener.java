package com.tetherolide.ui.chat;

import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.StreamListener;
import com.tetherolide.ui.UiScheduler;
import java.util.concurrent.atomic.AtomicBoolean;

/** Coalesces stream deltas into one UI update at a time. */
public class ChatStreamListener implements StreamListener {

    private static final int MAX_TEXT_CHARS = 256 * 1024;

    private final StringBuilder text = new StringBuilder();
    private final AtomicBoolean updatePending = new AtomicBoolean(false);
    private final Runnable updateCallback;
    private final UiScheduler scheduler;
    private volatile TokenUsage usage;
    private volatile String error;
    private volatile String finishReason;
    private volatile boolean complete;
    private volatile boolean truncated;
    private int deliveredLength;

    public ChatStreamListener(Runnable updateCallbackValue) {
        this(updateCallbackValue, UiScheduler.platform());
    }

    /** Tests pass a scheduler that runs inline because no toolkit is started. */
    public ChatStreamListener(Runnable updateCallbackValue, UiScheduler schedulerValue) {
        this.updateCallback = updateCallbackValue;
        this.scheduler = schedulerValue;
    }

    public void onChunk(InferenceChunk chunk) {
        if (chunk == null) {
            return;
        }
        String reported = chunk.getFinishReason();
        if (reported != null && reported.length() > 0) {
            finishReason = reported;
        }
        String type = chunk.getType();
        if (InferenceChunk.DELTA.equals(type)) {
            appendDelta(chunk.getText());
            requestUpdate();
        } else if (InferenceChunk.USAGE.equals(type)) {
            usage = chunk.getUsage();
        } else if (InferenceChunk.ERROR.equals(type)) {
            error = chunk.getText();
            complete = true;
            requestUpdate();
        } else if (InferenceChunk.DONE.equals(type)) {
            complete = true;
            requestUpdate();
        }
    }

    private void appendDelta(String delta) {
        if (delta == null || delta.length() == 0) {
            return;
        }
        // Appends arrive on a worker thread; reads (getText/consumeNewText) run on the FX thread.
        synchronized (text) {
            if (truncated) {
                return;
            }
            int room = MAX_TEXT_CHARS - text.length();
            if (delta.length() > room) {
                // The cap bounds memory; any delta beyond it is deliberately discarded.
                if (room > 0) {
                    int end = room;
                    if (Character.isHighSurrogate(delta.charAt(end - 1))) {
                        end--;
                    }
                    text.append(delta, 0, end);
                }
                truncated = true;
                if (error == null) {
                    error = "Output truncated after " + MAX_TEXT_CHARS + " characters.";
                }
            } else {
                text.append(delta);
            }
        }
    }

    public void onError(Throwable failure) {
        error = failure == null ? "Unknown error" : failure.getMessage();
        complete = true;
        requestUpdate();
    }

    public void onComplete() {
        complete = true;
        requestUpdate();
    }

    private void requestUpdate() {
        if (updatePending.compareAndSet(false, true)) {
            scheduler.run(updateCallback);
        }
    }

    public boolean consumeUpdateFlag() {
        return updatePending.compareAndSet(true, false);
    }

    public String getText() {
        synchronized (text) {
            return text.toString();
        }
    }

    /**
     * Returns only the text appended since the previous call, so the UI can append a delta
     * instead of copying and re-laying out the whole answer on every update.
     */
    public String consumeNewText() {
        synchronized (text) {
            int length = text.length();
            if (deliveredLength >= length) {
                return "";
            }
            String delta = text.substring(deliveredLength, length);
            deliveredLength = length;
            return delta;
        }
    }

    public TokenUsage getUsage() {
        return usage;
    }

    public String getError() {
        return error;
    }

    public String getFinishReason() {
        return finishReason;
    }

    public boolean isComplete() {
        return complete;
    }

    public boolean isTruncated() {
        return truncated;
    }
}
