package com.tetherolide.provider.compatibility;

import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.StreamListener;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;

/** Named listener that records streaming output for one fixture call. */
final class CompatibilityStreamListener implements StreamListener {

    final ArrayList<InferenceChunk> chunks = new ArrayList<InferenceChunk>();
    final CountDownLatch finished = new CountDownLatch(1);
    volatile Throwable error;
    volatile boolean complete;

    public void onChunk(InferenceChunk chunk) {
        chunks.add(chunk);
    }

    public void onError(Throwable failure) {
        error = failure;
        finished.countDown();
    }

    public void onComplete() {
        complete = true;
        finished.countDown();
    }

    boolean has(String type) {
        for (int index = 0; index < chunks.size(); index++) {
            if (type.equals(chunks.get(index).getType())) {
                return true;
            }
        }
        return false;
    }

    String text(String type) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < chunks.size(); index++) {
            InferenceChunk chunk = chunks.get(index);
            if (type.equals(chunk.getType())) {
                result.append(chunk.getText());
            }
        }
        return result.toString();
    }
}
