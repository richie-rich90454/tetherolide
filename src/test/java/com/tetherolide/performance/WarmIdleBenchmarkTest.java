package com.tetherolide.performance;

import com.tetherolide.app.AppState;
import com.tetherolide.diagnostics.CachedRssProbe;
import com.tetherolide.diagnostics.PlatformRssSource;
import com.tetherolide.stress.StressFiles;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * FULL_PLAN 16.6 / 24: records warm-idle heap and RSS against the provisional targets
 * without failing the build. This produces the evidence needed to settle the proposed
 * 384 MiB RSS revision. RSS covers the whole test JVM, which is an upper bound for the
 * packaged application.
 */
public class WarmIdleBenchmarkTest {

    private static final long HEAP_TARGET_BYTES = 96L * 1024L * 1024L;
    private static final long RSS_TARGET_BYTES = 180L * 1024L * 1024L;
    private static final long PROPOSED_RSS_BYTES = 384L * 1024L * 1024L;

    @Test
    @Timeout(300)
    public void warmIdleHeapAndRssAreRecordedAgainstTargets() throws Exception {
        Assumptions.assumeTrue(BenchmarkSupport.benchmarkEnabled(),
            "Set -D" + BenchmarkSupport.BENCHMARK_PROPERTY + "=true to run the warm-idle probe");

        Path directory = StressFiles.newDirectory("tetherolide-warm-idle-benchmark-");
        AppState state = null;
        try {
            state = AppState.create(directory);
            state.getDiagnostics().sample();

            long heap = BenchmarkSupport.settledHeap();
            CachedRssProbe probe = new CachedRssProbe(new PlatformRssSource());
            long rss = probe.readBytes(System.currentTimeMillis());

            report("warm idle heap", heap, HEAP_TARGET_BYTES);
            if (rss >= 0L) {
                report("warm idle RSS", rss, RSS_TARGET_BYTES);
                report("warm idle RSS vs proposed 384 MiB", rss, PROPOSED_RSS_BYTES);
            } else {
                System.out.println("[warm] RSS unavailable through the platform probe");
            }
            Assertions.assertTrue(heap > 0L);
        } finally {
            if (state != null) {
                state.close();
            }
            StressFiles.delete(directory);
        }
    }

    private static void report(String label, long measured, long target) {
        long margin = target - measured;
        String verdict = margin >= 0L ? "PASS" : "OVER";
        System.out.println("[warm] " + label + ": " + BenchmarkSupport.mib(measured)
            + " MiB vs " + BenchmarkSupport.mib(target) + " MiB target -> " + verdict
            + " (margin " + BenchmarkSupport.mib(margin) + " MiB)");
    }
}
