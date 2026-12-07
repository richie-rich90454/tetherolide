package com.tetherolide.performance;

import com.tetherolide.app.AppState;
import com.tetherolide.stress.StressFiles;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** FULL_PLAN 24: cold and warm application startup with generous hard ceilings. */
public class StartupBenchmarkTest {

    private static final long COLD_CEILING_MILLIS = 120000L;
    private static final long WARM_CEILING_MILLIS = 60000L;

    @Test
    @Timeout(180)
    public void coldAndWarmStartupStayUnderCeilings() throws Exception {
        Path directory = StressFiles.newDirectory("tetherolide-startup-benchmark-");
        AppState cold = null;
        AppState warm = null;
        try {
            long coldStart = System.nanoTime();
            cold = AppState.create(directory);
            long coldNanos = System.nanoTime() - coldStart;
            Assertions.assertNotNull(cold.getTools().find("read_file"));
            cold.close();
            cold = null;

            long warmStart = System.nanoTime();
            warm = AppState.create(directory);
            long warmNanos = System.nanoTime() - warmStart;
            Assertions.assertNotNull(warm.getTools().find("read_file"));

            System.out.println("[startup] cold: " + BenchmarkSupport.millis(coldNanos)
                + " ms (ceiling " + COLD_CEILING_MILLIS + " ms)");
            System.out.println("[startup] warm: " + BenchmarkSupport.millis(warmNanos)
                + " ms (ceiling " + WARM_CEILING_MILLIS + " ms)");

            Assertions.assertTrue(coldNanos / 1000000L <= COLD_CEILING_MILLIS,
                "Cold startup exceeded " + COLD_CEILING_MILLIS + " ms");
            Assertions.assertTrue(warmNanos / 1000000L <= WARM_CEILING_MILLIS,
                "Warm startup exceeded " + WARM_CEILING_MILLIS + " ms");
        } finally {
            if (cold != null) {
                cold.close();
            }
            if (warm != null) {
                warm.close();
            }
            StressFiles.delete(directory);
        }
    }
}
