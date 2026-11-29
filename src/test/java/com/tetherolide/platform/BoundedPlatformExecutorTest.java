package com.tetherolide.platform;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

public class BoundedPlatformExecutorTest {

    @Test
    public void rejectsWhenQueueIsFull() throws InterruptedException {
        final BoundedPlatformExecutor executor = new BoundedPlatformExecutor("reject-test", 1, 1);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            executor.submit(new BlockingTask(started, release));
            Assertions.assertTrue(started.await(2, TimeUnit.SECONDS));
            executor.submit(new NoOpTask());
            Assertions.assertThrows(RejectedExecutionException.class, new Executable() {
                public void execute() {
                    executor.submit(new NoOpTask());
                }
            });
        } finally {
            release.countDown();
            executor.shutdown();
        }
    }

    @Test
    public void namesWorkerThreads() throws InterruptedException {
        BoundedPlatformExecutor executor = new BoundedPlatformExecutor("named-test", 1, 1);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> observedName = new AtomicReference<String>();
        try {
            executor.submit(new NameCaptureTask(observedName, done));
            Assertions.assertTrue(done.await(2, TimeUnit.SECONDS));
            String value = observedName.get();
            Assertions.assertNotNull(value);
            Assertions.assertTrue(value.startsWith("named-test-"),
                "Unexpected thread name: " + value);
        } finally {
            executor.shutdown();
        }
    }

    @Test
    public void shutdownStopsAcceptingTasks() throws InterruptedException {
        final BoundedPlatformExecutor executor = new BoundedPlatformExecutor("shutdown-test", 1, 2);
        CountDownLatch done = new CountDownLatch(1);
        executor.submit(new CountDownTask(done));
        Assertions.assertTrue(done.await(2, TimeUnit.SECONDS));
        executor.shutdown();
        Assertions.assertThrows(RejectedExecutionException.class, new Executable() {
            public void execute() {
                executor.submit(new NoOpTask());
            }
        });
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (executor.activeCount() > 0 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        Assertions.assertEquals(0, executor.activeCount());
    }

    private static class NoOpTask implements Runnable {

        public void run() {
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

    private static class NameCaptureTask implements Runnable {

        private final AtomicReference<String> target;
        private final CountDownLatch done;

        NameCaptureTask(AtomicReference<String> targetValue, CountDownLatch doneValue) {
            this.target = targetValue;
            this.done = doneValue;
        }

        public void run() {
            target.set(Thread.currentThread().getName());
            done.countDown();
        }
    }
}
