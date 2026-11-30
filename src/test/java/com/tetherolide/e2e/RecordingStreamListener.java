package com.tetherolide.e2e;

import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.StreamListener;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Named stream listener that records deltas, usage chunks and terminal state. */
final class RecordingStreamListener implements StreamListener {

    private final StringBuilder text = new StringBuilder();
    private final CountDownLatch finished = new CountDownLatch(1);
    private volatile TokenUsage usage;
    private volatile String error = "";
    private volatile String finishReason = "";
    private volatile boolean complete;
    private int deltaChunks;
    private int usageChunks;

    public void onChunk(InferenceChunk chunk) {
        if (chunk == null) {
            return;
        }
        String type = chunk.getType();
        if (InferenceChunk.DELTA.equals(type)) {
            text.append(chunk.getText());
            deltaChunks++;
        } else if (InferenceChunk.USAGE.equals(type)) {
            usage = chunk.getUsage();
            usageChunks++;
        } else if (InferenceChunk.DONE.equals(type)) {
            finishReason = chunk.getFinishReason();
        } else if (InferenceChunk.ERROR.equals(type)) {
            error = chunk.getText();
            finished.countDown();
        }
    }

    public void onError(Throwable failure) {
        error = failure == null ? "unknown error" : String.valueOf(failure.getMessage());
        finished.countDown();
    }

    public void onComplete() {
        complete = true;
        finished.countDown();
    }

    boolean await(int seconds) throws InterruptedException {
        return finished.await(seconds, TimeUnit.SECONDS);
    }

    String getText() {
        return text.toString();
    }

    TokenUsage getUsage() {
        return usage;
    }

    String getError() {
        return error;
    }

    String getFinishReason() {
        return finishReason;
    }

    boolean isComplete() {
        return complete;
    }

    int getDeltaChunks() {
        return deltaChunks;
    }

    int getUsageChunks() {
        return usageChunks;
    }
}
