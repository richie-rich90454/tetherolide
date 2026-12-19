package com.tetherolide.performance;

import com.tetherolide.platform.BoundedPlatformExecutor;
import com.tetherolide.platform.TaskExecutor;
import com.tetherolide.platform.VirtualThreadExecutor;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * FULL_PLAN 4.5: runs the same bounded streaming and agent workloads on the Java 17
 * platform-thread executor and on the reflective virtual-thread executor, then prints
 * throughput, p50/p95 latency and heap delta for each.
 *
 * Both executors are configured with the same concurrency bound so the comparison
 * isolates the runtime, not the configuration. Assertions are generous floors only;
 * the printed numbers are informational, like the other benchmarks in this package.
 */
public class ExecutorRuntimeBenchmarkTest {

    private static final int CONCURRENCY = 8;
    private static final int QUEUE_CAPACITY = 1024;
    private static final int STREAM_TASKS = 32;
    private static final int STREAM_CHUNKS_PER_TASK = 256;
    private static final int LISTENER_CAPACITY = 64;
    private static final int AGENT_WAVES = 8;
    private static final int AGENT_CHUNKS_PER_RUN = 16;
    private static final long WAIT_SECONDS = 30L;
    private static final double MINIMUM_STREAM_CHUNKS_PER_SECOND = 500.0;
    private static final double MINIMUM_AGENT_RUNS_PER_SECOND = 5.0;
    private static final long HEAP_CEILING_BYTES = 256L * 1024L * 1024L;

    @Test
    @Timeout(180)
    public void platformAndVirtualExecutorsRunTheSameBoundedWorkloads() throws Exception {
        System.out.println("[executor] runtime: JDK " + System.getProperty("java.version")
            + " (" + System.getProperty("java.vm.name") + "), processors: "
            + Runtime.getRuntime().availableProcessors());

        Measurement platformStreaming;
        Measurement platformAgents;
        BoundedPlatformExecutor platform = new BoundedPlatformExecutor(
            "platform-" + CONCURRENCY, CONCURRENCY, QUEUE_CAPACITY);
        try {
            platformStreaming = measureStreaming(platform);
            platformAgents = measureAgents(platform);
        } finally {
            platform.shutdown();
        }

        Measurement virtualStreaming = null;
        Measurement virtualAgents = null;
        String virtualRuntime = "not measured";
        if (VirtualThreadExecutor.isAvailable()) {
            VirtualThreadExecutor virtual = new VirtualThreadExecutor(
                "virtual-" + CONCURRENCY, CONCURRENCY);
            try {
                virtualStreaming = measureStreaming(virtual);
                virtualAgents = measureAgents(virtual);
            } finally {
                virtual.shutdown();
            }
            virtualRuntime = "virtual threads";
        } else {
            virtualRuntime = "skipped: virtual threads are unavailable on this runtime"
                + " (requires Java 21 or newer)";
        }

        platformStreaming.print();
        platformAgents.print();
        if (virtualStreaming == null) {
            System.out.println("[executor] virtual threads: " + virtualRuntime);
        } else {
            virtualStreaming.print();
            virtualAgents.print();
            printComparison(platformStreaming, virtualStreaming);
            printComparison(platformAgents, virtualAgents);
        }

        assertHealthy(platformStreaming, MINIMUM_STREAM_CHUNKS_PER_SECOND);
        assertHealthy(platformAgents, MINIMUM_AGENT_RUNS_PER_SECOND);
        if (virtualStreaming != null) {
            assertHealthy(virtualStreaming, MINIMUM_STREAM_CHUNKS_PER_SECOND);
            assertHealthy(virtualAgents, MINIMUM_AGENT_RUNS_PER_SECOND);
        }
    }

    /** Feeds bounded streams through the executor in waves of the concurrency bound. */
    private static Measurement measureStreaming(TaskExecutor executor) throws Exception {
        int totalChunks = STREAM_TASKS * (STREAM_CHUNKS_PER_TASK + 1);
        long[] latencies = new long[STREAM_TASKS];
        AtomicInteger chunks = new AtomicInteger();
        long heapBefore = BenchmarkSupport.settledHeap();
        long start = System.nanoTime();
        int completed = 0;
        while (completed < STREAM_TASKS) {
            int wave = Math.min(CONCURRENCY, STREAM_TASKS - completed);
            CountDownLatch done = new CountDownLatch(wave);
            for (int index = 0; index < wave; index++) {
                int slot = completed + index;
                BenchmarkSupport.BoundedListener listener =
                    new BenchmarkSupport.BoundedListener(LISTENER_CAPACITY);
                executor.submit(new StreamingTask(listener, STREAM_CHUNKS_PER_TASK, done,
                    latencies, slot, System.nanoTime(), chunks));
            }
            Assertions.assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS),
                executor.name() + " streaming wave did not finish");
            awaitIdle(executor);
            completed += wave;
        }
        long elapsed = System.nanoTime() - start;
        long heapAfter = BenchmarkSupport.settledHeap();
        Assertions.assertEquals(totalChunks, chunks.get(),
            executor.name() + " lost stream chunks");
        return new Measurement(executor.name(), "streaming", STREAM_TASKS, totalChunks,
            elapsed, heapAfter - heapBefore, latencies);
    }

    /** Runs agent-shaped tasks that wait for a release gate before consuming a stream. */
    private static Measurement measureAgents(TaskExecutor executor) throws Exception {
        int totalRuns = AGENT_WAVES * CONCURRENCY;
        long[] latencies = new long[totalRuns];
        AtomicInteger chunks = new AtomicInteger();
        long heapBefore = BenchmarkSupport.settledHeap();
        long start = System.nanoTime();
        int completed = 0;
        for (int wave = 0; wave < AGENT_WAVES; wave++) {
            CountDownLatch started = new CountDownLatch(CONCURRENCY);
            CountDownLatch release = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(CONCURRENCY);
            for (int index = 0; index < CONCURRENCY; index++) {
                int slot = completed + index;
                BenchmarkSupport.BoundedListener listener =
                    new BenchmarkSupport.BoundedListener(LISTENER_CAPACITY);
                executor.submit(new AgentRunTask(listener, AGENT_CHUNKS_PER_RUN, started,
                    release, done, latencies, slot, System.nanoTime(), chunks));
            }
            Assertions.assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS),
                executor.name() + " agent wave never started");
            release.countDown();
            Assertions.assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS),
                executor.name() + " agent wave did not finish");
            awaitIdle(executor);
            completed += CONCURRENCY;
        }
        long elapsed = System.nanoTime() - start;
        long heapAfter = BenchmarkSupport.settledHeap();
        Assertions.assertEquals(totalRuns * (AGENT_CHUNKS_PER_RUN + 1), chunks.get(),
            executor.name() + " lost agent chunks");
        return new Measurement(executor.name(), "agent-runs", totalRuns, totalRuns,
            elapsed, heapAfter - heapBefore, latencies);
    }

    /** Waits until no accepted task is still running, so the next wave starts clean. */
    private static void awaitIdle(TaskExecutor executor) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (executor.activeCount() > 0) {
            if (System.nanoTime() > deadline) {
                Assertions.fail("executor " + executor.name() + " never became idle");
            }
            Thread.yield();
        }
    }

    private static void printComparison(Measurement platform, Measurement virtual) {
        System.out.println("[executor] " + platform.workload + " comparison:"
            + " platform throughput=" + platform.perSecond() + " " + platform.unitLabel()
            + ", virtual throughput=" + virtual.perSecond() + " " + virtual.unitLabel()
            + ", ratio=" + (virtual.perSecond() / platform.perSecond())
            + "; platform p95=" + platform.percentileMillis(0.95) + " ms"
            + ", virtual p95=" + virtual.percentileMillis(0.95) + " ms");
    }

    private static void assertHealthy(Measurement measurement, double minimumRate) {
        Assertions.assertTrue(measurement.perSecond() >= minimumRate,
            measurement.executor + " " + measurement.workload + " rate "
                + measurement.perSecond() + " is below " + minimumRate);
        Assertions.assertTrue(measurement.heapDeltaBytes <= HEAP_CEILING_BYTES,
            measurement.executor + " retained " + BenchmarkSupport.mib(
                measurement.heapDeltaBytes) + " MiB");
    }

    /** Emits one bounded stream, then records its latency and chunk count. */
    private static final class StreamingTask implements Runnable {

        private final BenchmarkSupport.BoundedListener listener;
        private final int chunkCount;
        private final CountDownLatch done;
        private final long[] latencies;
        private final int slot;
        private final long submittedAt;
        private final AtomicInteger chunks;

        StreamingTask(BenchmarkSupport.BoundedListener target, int count,
                      CountDownLatch doneLatch, long[] latencySlots, int slotIndex,
                      long submittedNanos, AtomicInteger chunkCounter) {
            this.listener = target;
            this.chunkCount = count;
            this.done = doneLatch;
            this.latencies = latencySlots;
            this.slot = slotIndex;
            this.submittedAt = submittedNanos;
            this.chunks = chunkCounter;
        }

        public void run() {
            try {
                new BenchmarkSupport.StreamEmitTask(this.listener, this.chunkCount).run();
                this.chunks.addAndGet(this.listener.getChunks());
            } finally {
                this.latencies[this.slot] = System.nanoTime() - this.submittedAt;
                this.done.countDown();
            }
        }
    }

    /** Waits for a release gate like a provider call, then consumes a small stream. */
    private static final class AgentRunTask implements Runnable {

        private final BenchmarkSupport.BoundedListener listener;
        private final int chunkCount;
        private final CountDownLatch started;
        private final CountDownLatch release;
        private final CountDownLatch done;
        private final long[] latencies;
        private final int slot;
        private final long submittedAt;
        private final AtomicInteger chunks;

        AgentRunTask(BenchmarkSupport.BoundedListener target, int count,
                     CountDownLatch startedLatch, CountDownLatch releaseLatch,
                     CountDownLatch doneLatch, long[] latencySlots, int slotIndex,
                     long submittedNanos, AtomicInteger chunkCounter) {
            this.listener = target;
            this.chunkCount = count;
            this.started = startedLatch;
            this.release = releaseLatch;
            this.done = doneLatch;
            this.latencies = latencySlots;
            this.slot = slotIndex;
            this.submittedAt = submittedNanos;
            this.chunks = chunkCounter;
        }

        public void run() {
            this.started.countDown();
            try {
                if (this.release.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                    new BenchmarkSupport.StreamEmitTask(this.listener, this.chunkCount).run();
                    this.chunks.addAndGet(this.listener.getChunks());
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } finally {
                this.latencies[this.slot] = System.nanoTime() - this.submittedAt;
                this.done.countDown();
            }
        }
    }

    /** One measured workload on one executor: rate, percentiles and heap delta. */
    private static final class Measurement {

        private final String executor;
        private final String workload;
        private final int taskCount;
        private final int unitCount;
        private final long elapsedNanos;
        private final long heapDeltaBytes;
        private final long[] latencies;

        Measurement(String executorName, String workloadName, int tasks, int units,
                     long elapsed, long heapDelta, long[] latencySamples) {
            this.executor = executorName;
            this.workload = workloadName;
            this.taskCount = tasks;
            this.unitCount = units;
            this.elapsedNanos = elapsed;
            this.heapDeltaBytes = heapDelta;
            this.latencies = latencySamples;
        }

        double perSecond() {
            return this.unitCount / (this.elapsedNanos / 1000000000.0);
        }

        String unitLabel() {
            if ("streaming".equals(this.workload)) {
                return "chunks/s";
            }
            return "runs/s";
        }

        double percentileMillis(double fraction) {
            long[] sorted = new long[this.latencies.length];
            System.arraycopy(this.latencies, 0, sorted, 0, sorted.length);
            Arrays.sort(sorted);
            int index = (int) Math.ceil(fraction * sorted.length) - 1;
            if (index < 0) {
                index = 0;
            }
            if (index >= sorted.length) {
                index = sorted.length - 1;
            }
            return sorted[index] / 1000000.0;
        }

        void print() {
            System.out.println("[executor] " + this.executor + " " + this.workload
                + ": tasks=" + this.taskCount + " units=" + this.unitCount
                + " elapsed=" + BenchmarkSupport.millis(this.elapsedNanos) + " ms"
                + " throughput=" + perSecond() + " " + unitLabel()
                + " p50=" + percentileMillis(0.50) + " ms"
                + " p95=" + percentileMillis(0.95) + " ms"
                + " heapDelta=" + BenchmarkSupport.mib(this.heapDeltaBytes) + " MiB");
        }
    }
}
