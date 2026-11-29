package com.tetherolide.platform;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

public class VirtualThreadExecutorTest {

    @Test
    public void unavailableOnJava17ThrowsClearException() {
        if (RuntimeProfile.currentFeatureVersion() >= 21 && VirtualThreadExecutor.isAvailable()) {
            return;
        }
        UnsupportedOperationException error = Assertions.assertThrows(
            UnsupportedOperationException.class, new Executable() {
                public void execute() {
                    new VirtualThreadExecutor("unavailable-test", 4);
                }
            });
        Assertions.assertTrue(error.getMessage().contains("Java 21"),
            "Unexpected message: " + error.getMessage());
    }

    @Test
    public void runsTasksWhenAvailable() throws InterruptedException {
        if (!VirtualThreadExecutor.isAvailable()) {
            return;
        }
        VirtualThreadExecutor executor = new VirtualThreadExecutor("virtual-test", 4);
        CountDownLatch done = new CountDownLatch(1);
        try {
            executor.submit(new CountDownTask(done));
            Assertions.assertTrue(done.await(2, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (executor.activeCount() > 0 && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            Assertions.assertEquals(0, executor.activeCount());
        } finally {
            executor.shutdown();
        }
    }

    @Test
    public void rejectsWhenConcurrencyLimitIsReached() throws InterruptedException {
        if (!VirtualThreadExecutor.isAvailable()) {
            return;
        }
        final VirtualThreadExecutor executor = new VirtualThreadExecutor("virtual-limit-test", 1);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            executor.submit(new BlockingTask(started, release));
            Assertions.assertTrue(started.await(2, TimeUnit.SECONDS));
            Assertions.assertThrows(RejectedExecutionException.class, new Executable() {
                public void execute() {
                    executor.submit(new CountDownTask(new CountDownLatch(1)));
                }
            });
        } finally {
            release.countDown();
            executor.shutdown();
        }
    }

    private static class CountDownTask implements Runnable {

        private final CountDownLatch latch;

        CountDownTask(CountDownLatch latchValue) {
            this.latch = latchValue;
        }

        public void run() {
            latch.countDown();
        }
    }

    private static class BlockingTask implements Runnable {

        private final CountDownLatch started;
        private final CountDownLatch release;

        BlockingTask(CountDownLatch startedValue, CountDownLatch releaseValue) {
            this.started = startedValue;
            this.release = releaseValue;
        }

        public void run() {
            started.countDown();
            try {
                release.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
