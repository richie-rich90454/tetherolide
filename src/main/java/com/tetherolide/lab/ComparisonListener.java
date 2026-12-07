package com.tetherolide.lab;

import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.StreamListener;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Named StreamListener that bounds output and records one side of a comparison. */
public final class ComparisonListener implements StreamListener {

    private final StringBuilder output = new StringBuilder();
    private final int maxChars;
    private final CountDownLatch finished = new CountDownLatch(1);
    private final long startNanos = System.nanoTime();
    private volatile TokenUsage usage;
    private volatile String error = "";
    private volatile String finishReason = "";
    private volatile boolean completed;
    private volatile boolean cancelled;

    public ComparisonListener(int maximumChars) {
        this.maxChars = maximumChars > 0 ? maximumChars : 65536;
    }

    public void onChunk(InferenceChunk chunk) {
        if (chunk == null) {
            return;
        }
        String type = chunk.getType();
        if (InferenceChunk.DELTA.equals(type)) {
            this.append(chunk.getText());
        } else if (InferenceChunk.USAGE.equals(type)) {
            this.usage = chunk.getUsage();
        } else if (InferenceChunk.ERROR.equals(type)) {
            this.error = chunk.getText() == null ? "Provider error" : chunk.getText();
            this.finished.countDown();
        } else if (InferenceChunk.DONE.equals(type)) {
            String reason = chunk.getFinishReason();
            if (reason != null) {
                this.finishReason = reason;
            }
            this.completed = true;
            this.finished.countDown();
        }
    }

    public void onError(Throwable failure) {
        if (failure != null) {
            String message = failure.getMessage();
            this.error = message == null || message.length() == 0
                ? failure.getClass().getSimpleName() : message;
        }
        this.finished.countDown();
    }

    public void onComplete() {
        this.completed = true;
        this.finished.countDown();
    }

    public boolean await(int seconds) throws InterruptedException {
        return this.finished.await(seconds, TimeUnit.SECONDS);
    }

    public void cancel() {
        // Why: a cancelled side must wake immediately even if its provider never responds.
        this.cancelled = true;
        this.finished.countDown();
    }

    public boolean isCancelled() {
        return this.cancelled;
    }

    public String getOutput() {
        synchronized (this.output) {
            return this.output.toString();
        }
    }

    public TokenUsage getUsage() {
        return this.usage;
    }

    public String getError() {
        return this.error;
    }

    public String getFinishReason() {
        return this.finishReason;
    }

    public boolean isCompleted() {
        return this.completed;
    }

    public long elapsedMillis() {
        return (System.nanoTime() - this.startNanos) / 1000000L;
    }

    private void append(String text) {
        if (text == null || text.length() == 0) {
            return;
        }
        synchronized (this.output) {
            int remaining = this.maxChars - this.output.length();
            if (remaining > 0) {
                this.output.append(text.substring(0, Math.min(remaining, text.length())));
            }
        }
    }
}
