package com.tetherolide.provider;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the provider worker pool against an unbounded pending queue. */
public class ProviderHttpBoundTest {

    @Test
    public void workerQueueIsBoundedAndRejectsWhenSaturated() throws InterruptedException {
        ThreadPoolExecutor pool = (ThreadPoolExecutor) ProviderHttp.executor();
        Assertions.assertTrue(pool.getQueue() instanceof ArrayBlockingQueue);
        int workers = pool.getMaximumPoolSize();
        CountDownLatch started = new CountDownLatch(workers);
        CountDownLatch release = new CountDownLatch(1);
        try {
            for (int index = 0; index < workers; index++) {
                pool.execute(new BlockingTask(started, release));
            }
            Assertions.assertTrue(started.await(5, TimeUnit.SECONDS));
            boolean rejected = false;
            for (int index = 0; index < workers + 128; index++) {
                try {
                    pool.execute(new NoOpTask());
                } catch (RejectedExecutionException expected) {
                    rejected = true;
                    break;
                }
            }
            Assertions.assertTrue(rejected, "The provider worker queue must be bounded");
        } finally {
            release.countDown();
        }
    }

    private static class NoOpTask implements Runnable {
        public void run() {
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
            this.started.countDown();
            try {
                this.release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
