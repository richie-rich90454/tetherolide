package com.tetherolide.provider;

import com.tetherolide.platform.VirtualThreadExecutor;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Guards the virtual-thread backed provider executor against unbounded work. */
public class ProviderVirtualExecutorTest {

    @Test
    public void boundedVirtualExecutorRejectsWhenSaturated() throws Exception {
        Assumptions.assumeTrue(VirtualThreadExecutor.isAvailable(),
                "virtual threads require Java 21 or newer");
        ProviderHttp.TaskExecutorService executor = new ProviderHttp.TaskExecutorService(
                new VirtualThreadExecutor("provider-test", 2));
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try {
            executor.execute(new BlockingTask(started, release));
            executor.execute(new BlockingTask(started, release));
            Assertions.assertTrue(started.await(5, TimeUnit.SECONDS));
            boolean rejected = false;
            try {
                executor.execute(new NoOpTask());
            } catch (RejectedExecutionException expected) {
                rejected = true;
            }
            Assertions.assertTrue(rejected, "The virtual provider executor must stay bounded");
        } finally {
            release.countDown();
            executor.shutdown();
        }
    }

    private static final class NoOpTask implements Runnable {
        public void run() {
        }
    }

    private static final class BlockingTask implements Runnable {

        private final CountDownLatch started;
        private final CountDownLatch release;

        BlockingTask(CountDownLatch startedValue, CountDownLatch releaseValue) {
            this.started = startedValue;
            this.release = releaseValue;
        }

        public void run() {
            this.started.countDown();
            try {
                this.release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
