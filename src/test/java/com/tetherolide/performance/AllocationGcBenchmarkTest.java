package com.tetherolide.performance;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * FULL_PLAN 24: allocation rate and GC pause recording for a bounded workload.
 *
 * <p>The bounded heap is supplied by the benchmark script (-Xmx256m). This test
 * asserts the workload completes without OutOfMemoryError and prints the measured
 * allocation rate and collector pause totals.</p>
 */
public class AllocationGcBenchmarkTest {

    private static final int ITERATIONS = 200000;
    private static final int BLOCK_SIZE = 32;
    private static final long TIME_CEILING_MILLIS = 60000L;

    // Written so the JIT cannot discard the workload as dead code.
    private static volatile long sink;

    @Test
    @Timeout(120)
    public void workloadRecordsAllocationRateAndGcPauses() {
        Runtime runtime = Runtime.getRuntime();
        long maxHeap = runtime.maxMemory();
        List<GarbageCollectorMXBean> collectors =
            ManagementFactory.getGarbageCollectorMXBeans();
        long collectionsBefore = totalCollectionCount(collectors);
        long pauseBefore = totalCollectionTime(collectors);

        ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        Assertions.assertTrue(bean instanceof com.sun.management.ThreadMXBean,
            "The JDK must expose thread allocation counting");
        com.sun.management.ThreadMXBean allocationBean =
            (com.sun.management.ThreadMXBean) bean;
        long threadId = Thread.currentThread().getId();
        long allocatedBefore = allocationBean.getThreadAllocatedBytes(threadId);

        long start = System.nanoTime();
        boolean completed = false;
        try {
            long checksum = 0L;
            for (int index = 0; index < ITERATIONS; index++) {
                int[] block = new int[BLOCK_SIZE];
                for (int offset = 0; offset < block.length; offset++) {
                    block[offset] = index + offset;
                }
                checksum += block[index % BLOCK_SIZE];
                checksum += ("allocation-" + index).length();
            }
            sink = checksum;
            completed = true;
        } catch (OutOfMemoryError error) {
            Assertions.fail("The workload exhausted the heap: " + error.getMessage());
        }
        long elapsed = System.nanoTime() - start;

        long allocatedAfter = allocationBean.getThreadAllocatedBytes(threadId);
        long collectionsAfter = totalCollectionCount(collectors);
        long pauseAfter = totalCollectionTime(collectors);
        long allocated = allocatedAfter - allocatedBefore;
        double seconds = elapsed / 1000000000.0;

        System.out.println("[allocation] max heap: " + BenchmarkSupport.mib(maxHeap) + " MiB");
        System.out.println("[allocation] elapsed: " + BenchmarkSupport.millis(elapsed) + " ms");
        System.out.println("[allocation] allocated: " + BenchmarkSupport.mib(allocated)
            + " MiB (" + (BenchmarkSupport.mib(allocated) / seconds) + " MiB/s)");
        System.out.println("[allocation] GC collections: " + (collectionsAfter - collectionsBefore)
            + ", pause total: " + (pauseAfter - pauseBefore) + " ms");

        Assertions.assertTrue(completed, "The workload did not finish");
        Assertions.assertTrue(sink != 0L, "The workload produced an empty checksum");
        Assertions.assertTrue(allocated > 0L, "Thread allocation counting returned nothing");
        Assertions.assertTrue(pauseAfter - pauseBefore >= 0L);
        Assertions.assertTrue(elapsed / 1000000L <= TIME_CEILING_MILLIS,
            "The workload took " + BenchmarkSupport.millis(elapsed) + " ms");
    }

    private static long totalCollectionCount(List<GarbageCollectorMXBean> collectors) {
        long total = 0L;
        for (int index = 0; index < collectors.size(); index++) {
            long value = collectors.get(index).getCollectionCount();
            if (value > 0L) {
                total += value;
            }
        }
        return total;
    }

    private static long totalCollectionTime(List<GarbageCollectorMXBean> collectors) {
        long total = 0L;
        for (int index = 0; index < collectors.size(); index++) {
            long value = collectors.get(index).getCollectionTime();
            if (value > 0L) {
                total += value;
            }
        }
        return total;
    }
}
