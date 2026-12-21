package com.tetherolide.platform;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Fixed platform-thread executor with a bounded queue, available on Java 17. */
public class BoundedPlatformExecutor implements TaskExecutor {

    private final String name;
    private final ThreadPoolExecutor delegate;

    public BoundedPlatformExecutor(String nameValue, int poolSizeValue, int queueCapacityValue) {
        if (nameValue == null || nameValue.trim().length() == 0) {
            throw new IllegalArgumentException("Executor name is required");
        }
        if (poolSizeValue < 1) {
            throw new IllegalArgumentException("Pool size must be at least one");
        }
        if (queueCapacityValue < 1) {
            throw new IllegalArgumentException("Queue capacity must be at least one");
        }
        this.name = nameValue;
        this.delegate = new ThreadPoolExecutor(poolSizeValue, poolSizeValue, 30L,
            TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(queueCapacityValue),
            new NamedThreadFactory(nameValue), new ExplicitRejection(nameValue));
        // why: an idle view must release its worker threads instead of pinning one forever.
        this.delegate.allowCoreThreadTimeOut(true);
    }

    public void submit(Runnable task) {
        if (task == null) {
            throw new NullPointerException("Task is required");
        }
        delegate.execute(task);
    }

    public void shutdown() {
        delegate.shutdown();
    }

    public int activeCount() {
        return delegate.getActiveCount();
    }

    public String name() {
        return name;
    }

    private static class NamedThreadFactory implements ThreadFactory {

        private final AtomicInteger counter = new AtomicInteger(1);
        private final String prefix;

        NamedThreadFactory(String prefixValue) {
            this.prefix = prefixValue;
        }

        public Thread newThread(Runnable body) {
            Thread thread = new Thread(body, prefix + "-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        }
    }

    private static class ExplicitRejection implements RejectedExecutionHandler {

        private final String owner;

        ExplicitRejection(String ownerValue) {
            this.owner = ownerValue;
        }

        public void rejectedExecution(Runnable task, ThreadPoolExecutor pool) {
            throw new RejectedExecutionException(
                "Executor " + owner + " is full; task was rejected");
        }
    }
}
