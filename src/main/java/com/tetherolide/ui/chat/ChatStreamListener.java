package com.tetherolide.ui.chat;

import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.StreamListener;
import java.util.concurrent.atomic.AtomicBoolean;

/** Coalesces stream deltas into one UI update at a time. */
public class ChatStreamListener implements StreamListener {

    private final StringBuilder text = new StringBuilder();
    private final AtomicBoolean updatePending = new AtomicBoolean(false);
    private final Runnable updateCallback;
    private volatile TokenUsage usage;
    private volatile String error;
    private volatile boolean complete;

    public ChatStreamListener(Runnable updateCallbackValue) {
        this.updateCallback = updateCallbackValue;
    }

    public void onChunk(InferenceChunk chunk) {
        if (chunk == null) {
            return;
        }
        String type = chunk.getType();
        if (InferenceChunk.DELTA.equals(type)) {
            text.append(chunk.getText());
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
            javafx.application.Platform.runLater(updateCallback);
        }
    }

    public boolean consumeUpdateFlag() {
        return updatePending.compareAndSet(true, false);
    }

    public String getText() {
        return text.toString();
    }

    public TokenUsage getUsage() {
        return usage;
    }

    public String getError() {
        return error;
    }

    public boolean isComplete() {
        return complete;
    }
}
