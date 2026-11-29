package com.tetherolide.failure;

import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.StreamListener;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/** Emits scripted chunks from a shared gate to exercise concurrent streams. */
public final class EmittingAdapter extends FakeAdapterBase {

    private final ExecutorService workers;
    private final CountDownLatch gate;
    private final CountDownLatch finished;
    private final int chunkCount;
    private final String failurePrefix;

    public EmittingAdapter(ExecutorService pool, CountDownLatch startGate, int streamCount,
                           int count, String failingModelId) {
        this.workers = pool;
        this.gate = startGate;
        this.finished = new CountDownLatch(streamCount);
        this.chunkCount = count;
        this.failurePrefix = failingModelId;
    }

    public boolean awaitCompletion(int seconds) throws InterruptedException {
        return this.finished.await(seconds, TimeUnit.SECONDS);
    }

    public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
        SimpleHandle handle = new SimpleHandle();
        EmitTask task = new EmitTask(request.getModelId(), listener, handle,
            this.gate, this.finished, this.chunkCount, this.failurePrefix);
        this.workers.submit(task);
        return handle;
    }

    private static final class EmitTask implements Runnable {

        private final String prefix;
        private final StreamListener listener;
        private final SimpleHandle handle;
        private final CountDownLatch gate;
        private final CountDownLatch finished;
        private final int chunkCount;
        private final String failurePrefix;

        EmitTask(String value, StreamListener target, SimpleHandle streamHandle,
                 CountDownLatch startGate, CountDownLatch doneGate, int count, String failingId) {
            this.prefix = value;
            this.listener = target;
            this.handle = streamHandle;
            this.gate = startGate;
            this.finished = doneGate;
            this.chunkCount = count;
            this.failurePrefix = failingId;
        }

        public void run() {
            try {
                this.gate.await();
                for (int index = 0; index < this.chunkCount; index++) {
                    if (this.handle.isCancelled()) {
                        break;
                    }
                    InferenceChunk chunk = new InferenceChunk();
                    chunk.setType(InferenceChunk.DELTA);
                    chunk.setText(this.prefix + ":" + index + "-padding-abcdefghijklmnopqrstuvwxyz");
                    this.listener.onChunk(chunk);
                }
                if (this.failurePrefix != null && this.failurePrefix.equals(this.prefix)
                        && !this.handle.isCancelled()) {
                    this.listener.onError(new IOException("stream " + this.prefix + " failed"));
                } else if (!this.handle.isCancelled()) {
                    InferenceChunk done = new InferenceChunk();
                    done.setType(InferenceChunk.DONE);
                    done.setFinishReason("stop");
                    this.listener.onChunk(done);
                    this.listener.onComplete();
                }
                this.handle.markDone();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } finally {
                this.finished.countDown();
            }
        }
    }

    private static final class SimpleHandle implements InferenceHandle {

        private volatile boolean cancelled;
        private volatile boolean done;

        public void cancel() {
            this.cancelled = true;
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
    }
}
