package com.tetherolide.performance;

import com.tetherolide.provider.InferenceRequest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** FULL_PLAN 24: streaming throughput through a bounded listener. */
public class StreamingThroughputBenchmarkTest {

    private static final int CHUNK_COUNT = 20000;
    private static final int LISTENER_CAPACITY = 4096;
    private static final long TIME_CEILING_MILLIS = 30000L;
    private static final long HEAP_CEILING_BYTES = 64L * 1024L * 1024L;
    private static final double MINIMUM_CHUNKS_PER_SECOND = 1000.0;

    @Test
    @Timeout(120)
    public void chunksStreamQuicklyIntoABoundedListener() throws Exception {
        BenchmarkSupport.StreamingAdapter adapter =
            new BenchmarkSupport.StreamingAdapter(CHUNK_COUNT);
        long heapBefore = BenchmarkSupport.settledHeap();
        try {
            BenchmarkSupport.BoundedListener listener =
                new BenchmarkSupport.BoundedListener(LISTENER_CAPACITY);
            InferenceRequest request = new InferenceRequest();
            request.setModelId("benchmark-stream");
            request.setAccount(BenchmarkSupport.account());

            long start = System.nanoTime();
            adapter.execute(request, listener);
            Assertions.assertTrue(listener.await(30), "the stream did not complete");
            long elapsed = System.nanoTime() - start;

            long heapAfter = BenchmarkSupport.settledHeap();
            long heapDelta = heapAfter - heapBefore;
            double seconds = elapsed / 1000000000.0;
            double chunksPerSecond = CHUNK_COUNT / seconds;

            System.out.println("[streaming] chunks: " + CHUNK_COUNT);
            System.out.println("[streaming] elapsed: " + BenchmarkSupport.millis(elapsed)
                + " ms (" + chunksPerSecond + " chunks/s)");
            System.out.println("[streaming] listener capacity: " + LISTENER_CAPACITY
                + " chars, stored: " + listener.getStoredLength()
                + ", dropped: " + listener.getDropped());
            System.out.println("[streaming] heap delta after collection: "
                + BenchmarkSupport.mib(heapDelta) + " MiB");

            Assertions.assertNull(listener.getError());
            Assertions.assertTrue(listener.isComplete());
            Assertions.assertEquals(CHUNK_COUNT + 1, listener.getChunks());
            Assertions.assertEquals(LISTENER_CAPACITY, listener.getStoredLength());
            Assertions.assertTrue(listener.getDropped() > 0);
            Assertions.assertTrue(chunksPerSecond >= MINIMUM_CHUNKS_PER_SECOND,
                "streaming rate " + chunksPerSecond + " chunks/s is below the floor");
            Assertions.assertTrue(heapDelta <= HEAP_CEILING_BYTES,
                "streaming retained " + BenchmarkSupport.mib(heapDelta) + " MiB");
            Assertions.assertTrue(elapsed / 1000000L <= TIME_CEILING_MILLIS,
                "streaming took " + BenchmarkSupport.millis(elapsed) + " ms");
        } finally {
            adapter.shutdown();
        }
    }
}
