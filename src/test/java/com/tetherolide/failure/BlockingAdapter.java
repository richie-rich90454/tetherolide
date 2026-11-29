package com.tetherolide.failure;

import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.StreamListener;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Blocks inference on a latch so cancellation can be injected deterministically. */
public final class BlockingAdapter extends FakeAdapterBase {

    private final String toolCallJson;
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch finished = new CountDownLatch(1);
    private volatile LatchHandle handle;

    public BlockingAdapter(String callJson) {
        this.toolCallJson = callJson;
    }

    public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
        LatchHandle created = new LatchHandle();
        this.handle = created;
        Thread worker = new Thread(new EmitTask(created, listener), "failure-blocking-stream");
        worker.setDaemon(true);
        worker.start();
        return created;
    }

    public LatchHandle handle() {
        return this.handle;
    }

    public boolean awaitStarted(int seconds) throws InterruptedException {
        return this.started.await(seconds, TimeUnit.SECONDS);
    }

    public boolean awaitFinished(int seconds) throws InterruptedException {
        return this.finished.await(seconds, TimeUnit.SECONDS);
    }

    private final class EmitTask implements Runnable {

        private final LatchHandle streamHandle;
        private final StreamListener listener;

        EmitTask(LatchHandle value, StreamListener target) {
            this.streamHandle = value;
            this.listener = target;
        }

        public void run() {
            started.countDown();
            try {
                streamHandle.awaitRelease(10);
                if (!streamHandle.isCancelled() && toolCallJson.length() > 0) {
                    InferenceChunk call = new InferenceChunk();
                    call.setType(InferenceChunk.TOOL_CALL);
                    call.setToolCallJson(toolCallJson);
                    listener.onChunk(call);
                }
                if (!streamHandle.isCancelled()) {
                    InferenceChunk done = new InferenceChunk();
                    done.setType(InferenceChunk.DONE);
                    done.setFinishReason("stop");
                    listener.onChunk(done);
                }
                // Cancellation still releases the waiting agent without claiming a result.
                listener.onComplete();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } finally {
                streamHandle.markDone();
                finished.countDown();
            }
        }
    }

    /** Handle whose cancel releases the blocking latch. */
    public static final class LatchHandle implements InferenceHandle {

        private final CountDownLatch release = new CountDownLatch(1);
        private volatile boolean cancelled;
        private volatile boolean done;

        public void cancel() {
            this.cancelled = true;
            this.release.countDown();
        }

        public boolean isCancelled() {
            return this.cancelled;
        }

        public boolean isDone() {
            return this.done || this.cancelled;
        }

        void markDone() {
            this.done = true;
        }

        void awaitRelease(int seconds) throws InterruptedException {
            this.release.await(seconds, TimeUnit.SECONDS);
        }
    }
}
