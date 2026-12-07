package com.tetherolide.performance;

import com.tetherolide.agent.AgentListener;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.InferenceChunk;
import com.tetherolide.provider.InferenceHandle;
import com.tetherolide.provider.InferenceRequest;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.provider.ProviderHealth;
import com.tetherolide.provider.StreamListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Shared local fixtures for the FULL_PLAN section 24 benchmark tests. */
final class BenchmarkSupport {

    /** Gate for measurements that are too slow for the ordinary suite. */
    static final String BENCHMARK_PROPERTY = "tetherolide.benchmark.enabled";

    private BenchmarkSupport() {
    }

    static boolean benchmarkEnabled() {
        return "true".equals(System.getProperty(BENCHMARK_PROPERTY));
    }

    static double millis(long nanos) {
        return nanos / 1000000.0;
    }

    static double mib(long bytes) {
        return bytes / (1024.0 * 1024.0);
    }

    /** Heap in use after repeated collections so transient garbage is gone. */
    static long settledHeap() throws InterruptedException {
        Runtime runtime = Runtime.getRuntime();
        for (int attempt = 0; attempt < 3; attempt++) {
            runtime.gc();
            Thread.sleep(50L);
        }
        return runtime.totalMemory() - runtime.freeMemory();
    }

    static ProviderAccount account() {
        ProviderAccount account = new ProviderAccount();
        account.setProviderId("benchmark-fixture");
        account.setDisplayName("Benchmark fixture");
        account.setEndpoint("http://127.0.0.1:9/v1");
        return account;
    }

    /** Adapter that answers immediately with a fixed text and completes the stream. */
    static final class AnsweringAdapter implements ProviderAdapter {

        private final String answer;

        AnsweringAdapter(String text) {
            this.answer = text;
        }

        public ProviderDescriptor descriptor() {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("benchmark-fixture");
            return descriptor;
        }

        public CompletionStage<Void> validate(ProviderAccount account) {
            return CompletableFuture.completedFuture(null);
        }

        public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
            return CompletableFuture.completedFuture(new ArrayList<ModelDescriptor>());
        }

        public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account,
                                                               String modelId) {
            return CompletableFuture.completedFuture(new ModelCapabilities());
        }

        public CompletionStage<ProviderHealth> health(ProviderAccount account) {
            return CompletableFuture.completedFuture(
                ProviderHealth.healthy(System.currentTimeMillis()));
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            InferenceChunk text = new InferenceChunk();
            text.setType(InferenceChunk.DELTA);
            text.setText(this.answer);
            listener.onChunk(text);
            InferenceChunk done = new InferenceChunk();
            done.setType(InferenceChunk.DONE);
            done.setFinishReason("stop");
            listener.onChunk(done);
            listener.onComplete();
            return new FinishedHandle();
        }
    }

    /** Handle for a request that already delivered its whole stream. */
    static final class FinishedHandle implements InferenceHandle {

        public void cancel() {
        }

        public boolean isCancelled() {
            return false;
        }

        public boolean isDone() {
            return true;
        }
    }

    /**
     * Adapter that emits one chunk, then waits until its handle is cancelled or the
     * test releases it. Used to time cancellation propagation without sleeps.
     */
    static final class GatedAdapter implements ProviderAdapter {

        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final CountDownLatch finished = new CountDownLatch(1);

        public ProviderDescriptor descriptor() {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("benchmark-fixture");
            return descriptor;
        }

        public CompletionStage<Void> validate(ProviderAccount account) {
            return CompletableFuture.completedFuture(null);
        }

        public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
            return CompletableFuture.completedFuture(new ArrayList<ModelDescriptor>());
        }

        public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account,
                                                               String modelId) {
            return CompletableFuture.completedFuture(new ModelCapabilities());
        }

        public CompletionStage<ProviderHealth> health(ProviderAccount account) {
            return CompletableFuture.completedFuture(
                ProviderHealth.healthy(System.currentTimeMillis()));
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            GatedHandle handle = new GatedHandle(listener, this.release);
            this.worker.execute(new GatedEmitTask(handle, this.started, this.finished));
            return handle;
        }

        boolean awaitStarted(int seconds) throws InterruptedException {
            return this.started.await(seconds, TimeUnit.SECONDS);
        }

        boolean awaitFinished(int seconds) throws InterruptedException {
            return this.finished.await(seconds, TimeUnit.SECONDS);
        }

        void release() {
            this.release.countDown();
        }

        void shutdown() {
            this.worker.shutdownNow();
        }
    }

    /** Emits a first chunk, blocks on release, then finishes according to cancellation. */
    static final class GatedEmitTask implements Runnable {

        private final GatedHandle handle;
        private final CountDownLatch started;
        private final CountDownLatch finished;

        GatedEmitTask(GatedHandle target, CountDownLatch startedLatch,
                      CountDownLatch finishedLatch) {
            this.handle = target;
            this.started = startedLatch;
            this.finished = finishedLatch;
        }

        public void run() {
            try {
                InferenceChunk first = new InferenceChunk();
                first.setType(InferenceChunk.DELTA);
                first.setText("tick");
                this.handle.getListener().onChunk(first);
                this.started.countDown();
                this.handle.awaitRelease();
                if (this.handle.isCancelled()) {
                    this.handle.getListener().onComplete();
                } else {
                    InferenceChunk done = new InferenceChunk();
                    done.setType(InferenceChunk.DONE);
                    done.setFinishReason("stop");
                    this.handle.getListener().onChunk(done);
                    this.handle.getListener().onComplete();
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } finally {
                this.handle.markDone();
                this.finished.countDown();
            }
        }
    }

    /** Handle whose cancel releases the blocked emitter. */
    static final class GatedHandle implements InferenceHandle {

        private final StreamListener listener;
        private final CountDownLatch release;
        private volatile boolean cancelled;
        private volatile boolean done;

        GatedHandle(StreamListener target, CountDownLatch releaseLatch) {
            this.listener = target;
            this.release = releaseLatch;
        }

        StreamListener getListener() {
            return this.listener;
        }

        void awaitRelease() throws InterruptedException {
            this.release.await(10L, TimeUnit.SECONDS);
        }

        void markDone() {
            this.done = true;
        }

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
    }

    /** Adapter that emits a fixed number of delta chunks from one worker thread. */
    static final class StreamingAdapter implements ProviderAdapter {

        private final int chunkCount;
        private final ExecutorService worker = Executors.newSingleThreadExecutor();

        StreamingAdapter(int count) {
            this.chunkCount = count;
        }

        public ProviderDescriptor descriptor() {
            ProviderDescriptor descriptor = new ProviderDescriptor();
            descriptor.setId("benchmark-fixture");
            return descriptor;
        }

        public CompletionStage<Void> validate(ProviderAccount account) {
            return CompletableFuture.completedFuture(null);
        }

        public CompletionStage<List<ModelDescriptor>> discoverModels(ProviderAccount account) {
            return CompletableFuture.completedFuture(new ArrayList<ModelDescriptor>());
        }

        public CompletionStage<ModelCapabilities> capabilities(ProviderAccount account,
                                                               String modelId) {
            return CompletableFuture.completedFuture(new ModelCapabilities());
        }

        public CompletionStage<ProviderHealth> health(ProviderAccount account) {
            return CompletableFuture.completedFuture(
                ProviderHealth.healthy(System.currentTimeMillis()));
        }

        public InferenceHandle execute(InferenceRequest request, StreamListener listener) {
            this.worker.execute(new StreamEmitTask(listener, this.chunkCount));
            return new FinishedHandle();
        }

        void shutdown() {
            this.worker.shutdownNow();
        }
    }

    /** Writes deltas, then a done chunk and completion callback. */
    static final class StreamEmitTask implements Runnable {

        private final StreamListener listener;
        private final int chunkCount;

        StreamEmitTask(StreamListener target, int count) {
            this.listener = target;
            this.chunkCount = count;
        }

        public void run() {
            for (int index = 0; index < this.chunkCount; index++) {
                InferenceChunk chunk = new InferenceChunk();
                chunk.setType(InferenceChunk.DELTA);
                chunk.setText("chunk-" + index + "-abcdefghij");
                this.listener.onChunk(chunk);
            }
            InferenceChunk done = new InferenceChunk();
            done.setType(InferenceChunk.DONE);
            done.setFinishReason("stop");
            this.listener.onChunk(done);
            this.listener.onComplete();
        }
    }

    /** Listener that keeps at most capacity characters, like the application bound. */
    static final class BoundedListener implements StreamListener {

        private final int capacity;
        private final StringBuilder stored = new StringBuilder();
        private final CountDownLatch done = new CountDownLatch(1);
        private int chunks;
        private int dropped;
        private boolean complete;
        private Throwable error;

        BoundedListener(int limit) {
            this.capacity = limit;
        }

        public synchronized void onChunk(InferenceChunk chunk) {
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

        public synchronized void onError(Throwable failure) {
            this.error = failure;
            this.done.countDown();
        }

        public synchronized void onComplete() {
            this.complete = true;
            this.done.countDown();
        }

        boolean await(int seconds) throws InterruptedException {
            return this.done.await(seconds, TimeUnit.SECONDS);
        }

        synchronized int getChunks() {
            return this.chunks;
        }

        synchronized int getStoredLength() {
            return this.stored.length();
        }

        synchronized int getDropped() {
            return this.dropped;
        }

        synchronized boolean isComplete() {
            return this.complete;
        }

        synchronized Throwable getError() {
            return this.error;
        }
    }

    /** Discards stream output; used to isolate provider-fixture overhead. */
    static final class NoOpListener implements StreamListener {

        public void onChunk(InferenceChunk chunk) {
        }

        public void onError(Throwable error) {
        }

        public void onComplete() {
        }
    }

    /** Agent listener that records the terminal outcome behind a latch. */
    static final class LatchListener implements AgentListener {

        private final CountDownLatch done;
        private volatile String error;
        private volatile AgentRun completedRun;
        private volatile AgentRun lastState;

        LatchListener(CountDownLatch latch) {
            this.done = latch;
        }

        public void onEvent(AgentEvent event) {
        }

        public void onState(AgentRun run) {
            this.lastState = run;
        }

        public void onOutput(String text) {
        }

        public void onComplete(AgentRun run) {
            this.completedRun = run;
            this.done.countDown();
        }

        public void onError(String message) {
            this.error = message;
            this.done.countDown();
        }

        boolean await(int seconds) throws InterruptedException {
            return this.done.await(seconds, TimeUnit.SECONDS);
        }

        String getError() {
            return this.error;
        }

        AgentRun getCompletedRun() {
            return this.completedRun;
        }

        AgentRun getLastState() {
            return this.lastState;
        }
    }

    /** In-memory agent store so benchmark runs never touch the disk. */
    static final class RecordingStore implements AgentStore {

        private final Map<UUID, AgentRun> runs = new HashMap<UUID, AgentRun>();
        private final Map<UUID, List<AgentEvent>> events =
            new HashMap<UUID, List<AgentEvent>>();
        private final Map<UUID, Checkpoint> checkpoints = new HashMap<UUID, Checkpoint>();

        public synchronized void saveRun(AgentRun run) {
            this.runs.put(run.getId(), run);
        }

        public synchronized AgentRun loadRun(UUID runId) {
            return this.runs.get(runId);
        }

        public synchronized List<AgentRun> loadResumableRuns() {
            return new ArrayList<AgentRun>(this.runs.values());
        }

        public synchronized void appendEvent(AgentEvent event) {
            List<AgentEvent> forRun = this.events.get(event.getRunId());
            if (forRun == null) {
                forRun = new ArrayList<AgentEvent>();
                this.events.put(event.getRunId(), forRun);
            }
            forRun.add(event);
        }

        public synchronized List<AgentEvent> loadEvents(UUID runId) {
            List<AgentEvent> forRun = this.events.get(runId);
            if (forRun == null) {
                return new ArrayList<AgentEvent>();
            }
            return new ArrayList<AgentEvent>(forRun);
        }

        public synchronized void saveCheckpoint(Checkpoint checkpoint) {
            Checkpoint previous = this.checkpoints.get(checkpoint.getRunId());
            if (previous == null || checkpoint.getSequence() >= previous.getSequence()) {
                this.checkpoints.put(checkpoint.getRunId(), checkpoint);
            }
        }

        public synchronized Checkpoint loadLatestCheckpoint(UUID runId) {
            return this.checkpoints.get(runId);
        }
    }
}
