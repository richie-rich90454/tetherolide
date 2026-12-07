package com.tetherolide.failure;

import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.StreamListener;
import java.io.IOException;

/** Loses the connection for a fixed number of attempts, then emits a short answer. */
public final class FlakyAdapter extends FakeAdapterBase {

    private final int failureCount;
    private final String message;
    private int attempts;

    public FlakyAdapter(int failures, String failureMessage) {
        this.failureCount = failures;
        this.message = failureMessage;
    }

    public int getAttempts() {
        return this.attempts;
    }

    public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
        this.attempts++;
        ImmediateHandle handle = new ImmediateHandle();
        if (this.attempts <= this.failureCount) {
            listener.onError(new IOException(this.message));
        } else {
            InferenceChunk delta = new InferenceChunk();
            delta.setType(InferenceChunk.DELTA);
            delta.setText("recovered after " + this.attempts + " attempts");
            listener.onChunk(delta);
            InferenceChunk done = new InferenceChunk();
            done.setType(InferenceChunk.DONE);
            done.setFinishReason("stop");
            listener.onChunk(done);
            listener.onComplete();
        }
        handle.markDone();
        return handle;
    }

    private static final class ImmediateHandle implements InferenceHandle {

        private volatile boolean cancelled;
        private volatile boolean done;

        public void cancel() {
            this.cancelled = true;
            this.done = true;
        }

        public boolean isCancelled() {
            return this.cancelled;
        }

        public boolean isDone() {
            return this.done;
        }

        void markDone() {
            this.done = true;
        }
    }
}
