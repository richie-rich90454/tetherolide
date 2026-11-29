package com.tetherolide.failure;

import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.StreamListener;
import java.io.IOException;

/** Emits an immediate provider failure without contacting any network. */
public final class FailingAdapter extends FakeAdapterBase {

    private final String message;

    public FailingAdapter(String failureMessage) {
        this.message = failureMessage;
    }

    public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
        ImmediateHandle handle = new ImmediateHandle();
        listener.onError(new IOException(this.message));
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
