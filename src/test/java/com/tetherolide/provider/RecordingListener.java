package com.tetherolide.provider;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;

/** Named StreamListener that records chunks and can cancel on the first delta. */
final class RecordingListener implements StreamListener {

    final ArrayList<InferenceChunk> chunks = new ArrayList<InferenceChunk>();
    final CountDownLatch finished = new CountDownLatch(1);
    volatile Throwable error;
    volatile boolean complete;
    volatile boolean cancelOnFirstDelta;
    volatile HttpInferenceHandle handle;

    public void onChunk(InferenceChunk chunk) {
        chunks.add(chunk);
        if (cancelOnFirstDelta && InferenceChunk.DELTA.equals(chunk.getType()) && handle != null) {
            handle.cancel();
        }
    }

    public void onError(Throwable failure) {
        error = failure;
        finished.countDown();
    }

    public void onComplete() {
        complete = true;
        finished.countDown();
    }
}
