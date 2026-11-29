package com.tetherolide.agent;

import com.tetherolide.domain.TokenUsage;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.StreamListener;
import java.util.concurrent.CountDownLatch;

/** Accumulates streamed output without creating objects per token. */
public class InferenceCollector implements StreamListener {

    private final StringBuilder text = new StringBuilder();
    private final StringBuilder toolText = new StringBuilder();
    private final CountDownLatch finished = new CountDownLatch(1);
    private volatile TokenUsage usage;
    private volatile String finishReason;
    private volatile String errorMessage;

    public void onChunk(InferenceChunk chunk) {
        if (chunk == null) {
            return;
        }
        String type = chunk.getType();
        if (InferenceChunk.DELTA.equals(type)) {
            text.append(chunk.getText());
        } else if (InferenceChunk.TOOL_CALL.equals(type)) {
            toolText.append(chunk.getToolCallJson());
        } else if (InferenceChunk.USAGE.equals(type)) {
            usage = chunk.getUsage();
        } else if (InferenceChunk.DONE.equals(type)) {
            if (chunk.getFinishReason() != null) {
                finishReason = chunk.getFinishReason();
            }
            finished.countDown();
        } else if (InferenceChunk.ERROR.equals(type)) {
            errorMessage = chunk.getText();
            finished.countDown();
        }
    }

    public void onError(Throwable error) {
        if (error != null) {
            errorMessage = error.getMessage();
        }
        finished.countDown();
    }

    public void onComplete() {
        finished.countDown();
    }

    public boolean await(int seconds) throws InterruptedException {
        return finished.await(seconds, java.util.concurrent.TimeUnit.SECONDS);
    }

    public String getText() {
        return text.toString();
    }

    public String getToolText() {
        return toolText.toString();
    }

    public TokenUsage getUsage() {
        return usage;
    }

    public String getFinishReason() {
        return finishReason;
    }

    public String getErrorMessage() {
        return errorMessage;
    }
}
