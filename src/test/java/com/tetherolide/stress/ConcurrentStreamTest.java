package com.tetherolide.stress;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.StreamListener;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Checks that concurrent fake streams stay isolated and bounded without lambdas. */
public class ConcurrentStreamTest {

    private static final int CAPACITY = 24;
    private static final int TIMEOUT_SECONDS = 10;

    @Test
    public void concurrentStreamsAreIsolatedAndBounded() throws Exception {
        int streamCount = StressConfig.streams();
        int chunkCount = StressConfig.iterations();
        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(streamCount);
        try {
            FakeStreamAdapter adapter = new FakeStreamAdapter(workers, gate, streamCount, chunkCount);
            ArrayList<BoundedCollector> collectors = new ArrayList<BoundedCollector>();
            ArrayList<InferenceHandle> handles = new ArrayList<InferenceHandle>();
            for (int index = 0; index < streamCount; index++) {
                InferenceRequest request = new InferenceRequest();
                request.setModelId("stream-" + index);
                BoundedCollector collector = new BoundedCollector(CAPACITY);
                handles.add(adapter.execute(request, collector));
                collectors.add(collector);
            }
            int cancelledIndex = streamCount - 1;
            handles.get(cancelledIndex).cancel();
            gate.countDown();
            Assertions.assertTrue(adapter.awaitCompletion(TIMEOUT_SECONDS),
                "Stream tasks did not finish");

            for (int index = 0; index < streamCount; index++) {
                BoundedCollector collector = collectors.get(index);
                InferenceHandle handle = handles.get(index);
                Assertions.assertNull(collector.getError());
                if (index == cancelledIndex) {
                    Assertions.assertTrue(handle.isCancelled());
                    Assertions.assertTrue(handle.isDone());
                    Assertions.assertEquals(0, collector.getChunks());
                    Assertions.assertEquals(0, collector.getStoredLength());
                    Assertions.assertFalse(collector.isComplete());
                } else {
                    Assertions.assertFalse(handle.isCancelled());
                    Assertions.assertTrue(handle.isDone());
                    Assertions.assertTrue(collector.isComplete());
                    Assertions.assertEquals(chunkCount + 1, collector.getChunks());

                    String modelId = "stream-" + index;
                    long expectedChars = 0;
                    for (int chunk = 0; chunk < chunkCount; chunk++) {
                        expectedChars += chunkText(modelId, chunk).length();
                    }
                    Assertions.assertEquals(CAPACITY, collector.getStoredLength());
                    Assertions.assertEquals(expectedChars - CAPACITY, collector.getDropped());
                    Assertions.assertEquals(chunkText(modelId, 0).substring(0, CAPACITY),
                        collector.getStoredText());
                    if (streamCount > 1) {
                        int other = (index + 1) % streamCount;
                        Assertions.assertFalse(collector.getStoredText().contains("stream-" + other + ":"));
                    }
                }
            }
            System.out.println("[stress] " + streamCount + " concurrent streams, "
                + chunkCount + " chunks each, bounded collector capacity " + CAPACITY);
        } finally {
            workers.shutdownNow();
        }
    }

    private static String chunkText(String modelId, int chunk) {
        return modelId + ":" + chunk + "-abcdefghijklmnopqrstuvwxyz0123456789";
    }

    private static class FakeStreamAdapter implements ProviderAdapter {

        private final ExecutorService workers;
        private final CountDownLatch gate;
        private final CountDownLatch finished;
        private final int chunkCount;

        FakeStreamAdapter(ExecutorService pool, CountDownLatch startGate, int streamCount, int count) {
            this.workers = pool;
            this.gate = startGate;
            this.finished = new CountDownLatch(streamCount);
            this.chunkCount = count;
        }

        boolean awaitCompletion(int seconds) throws InterruptedException {
            return this.finished.await(seconds, TimeUnit.SECONDS);
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            FakeStreamHandle handle = new FakeStreamHandle();
            EmitTask task = new EmitTask(request.getModelId(), listener, handle,
                this.gate, this.finished, this.chunkCount);
            this.workers.submit(task);
            return handle;
        }

        public ProviderDescriptor descriptor() {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("fake-stream");
            return descriptor;
        }

        public CompletionStage<Void> validate(ProviderAccount account) {
            return CompletableFuture.completedFuture(null);
        }

        public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
            return CompletableFuture.completedFuture(new ArrayList<ModelDescriptor>());
        }

        public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account, String modelId) {
            return CompletableFuture.completedFuture(new ModelCapabilities());
        }
    }

    private static class EmitTask implements Runnable {

        private final String modelId;
        private final StreamListener listener;
        private final FakeStreamHandle handle;
        private final CountDownLatch gate;
        private final CountDownLatch finished;
        private final int chunkCount;

        EmitTask(String id, StreamListener target, FakeStreamHandle streamHandle,
                 CountDownLatch startGate, CountDownLatch doneGate, int count) {
            this.modelId = id;
            this.listener = target;
            this.handle = streamHandle;
            this.gate = startGate;
            this.finished = doneGate;
            this.chunkCount = count;
        }

        public void run() {
            try {
                this.gate.await();
                if (!this.handle.isCancelled()) {
                    for (int chunk = 0; chunk < this.chunkCount; chunk++) {
                        if (this.handle.isCancelled()) {
                            break;
                        }
                        InferenceChunk value = new InferenceChunk();
                        value.setType(InferenceChunk.DELTA);
                        value.setText(chunkText(this.modelId, chunk));
                        this.listener.onChunk(value);
                    }
                    if (!this.handle.isCancelled()) {
                        InferenceChunk done = new InferenceChunk();
                        done.setType(InferenceChunk.DONE);
                        this.listener.onChunk(done);
                        this.listener.onComplete();
                    }
                }
                this.handle.markDone();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } finally {
                this.finished.countDown();
            }
        }
    }

    private static class FakeStreamHandle implements InferenceHandle {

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

    private static class BoundedCollector implements StreamListener {

        private final int capacity;
        private final StringBuilder stored = new StringBuilder();
        private volatile int chunks;
        private volatile int dropped;
        private volatile boolean complete;
        private volatile Throwable error;

        BoundedCollector(int limit) {
            this.capacity = limit;
        }

        public void onChunk(InferenceChunk chunk) {
            if (chunk == null) {
                return;
            }
            this.chunks++;
            if (InferenceChunk.DELTA.equals(chunk.getType())) {
                String value = chunk.getText();
                if (value == null) {
                    value = "";
                }
                int room = this.capacity - this.stored.length();
                if (room > 0) {
                    int keep = Math.min(room, value.length());
                    this.stored.append(value, 0, keep);
                    this.dropped += value.length() - keep;
                } else {
                    this.dropped += value.length();
                }
            } else if (InferenceChunk.ERROR.equals(chunk.getType())) {
                this.error = new IllegalStateException(chunk.getText());
            }
        }

        public void onError(Throwable failure) {
            this.error = failure;
        }

        public void onComplete() {
            this.complete = true;
        }

        int getChunks() {
            return this.chunks;
        }

        int getStoredLength() {
            return this.stored.length();
        }

        String getStoredText() {
            return this.stored.toString();
        }

        int getDropped() {
            return this.dropped;
        }

        boolean isComplete() {
            return this.complete;
        }

        Throwable getError() {
            return this.error;
        }
    }
}
