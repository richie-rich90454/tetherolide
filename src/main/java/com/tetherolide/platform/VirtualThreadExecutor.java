package com.tetherolide.platform;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;

/** Reflective virtual-thread adapter so shared source still compiles with --release 17. */
public class VirtualThreadExecutor implements TaskExecutor {

    private static final String FACTORY_CLASS = "java.util.concurrent.Executors";
    private static final String FACTORY_METHOD = "newVirtualThreadPerTaskExecutor";

    private final String name;
    private final int maxConcurrent;
    private final Semaphore permits;
    private final ExecutorService delegate;

    public VirtualThreadExecutor(String nameValue, int maxConcurrentValue) {
        if (nameValue == null || nameValue.trim().length() == 0) {
            throw new IllegalArgumentException("Executor name is required");
        }
        if (maxConcurrentValue < 1) {
            throw new IllegalArgumentException("Maximum concurrency must be at least one");
        }
        this.name = nameValue;
        this.maxConcurrent = maxConcurrentValue;
        this.permits = new Semaphore(maxConcurrentValue);
        this.delegate = createDelegate();
    }

    /** Checks the factory without constructing a thread, for profile selection. */
    public static boolean isAvailable() {
        try {
            Class<?> owner = Class.forName(FACTORY_CLASS);
            owner.getMethod(FACTORY_METHOD);
            return true;
        } catch (ClassNotFoundException error) {
            return false;
        } catch (NoSuchMethodException error) {
            return false;
        }
    }

    public void submit(Runnable task) {
        if (task == null) {
            throw new NullPointerException("Task is required");
        }
        if (!permits.tryAcquire()) {
            throw new RejectedExecutionException(
                "Executor " + name + " is full; task was rejected");
        }
        try {
            delegate.execute(new PermitReleasingTask(task, permits));
        } catch (RuntimeException error) {
            permits.release();
            throw error;
        }
    }

    public void shutdown() {
        delegate.shutdown();
    }

    public int activeCount() {
        return maxConcurrent - permits.availablePermits();
    }

    public String name() {
        return name;
    }

    private static ExecutorService createDelegate() {
        if (!isAvailable()) {
            throw new UnsupportedOperationException("Virtual threads require Java 21 or newer");
        }
        try {
            Class<?> owner = Class.forName(FACTORY_CLASS);
            Method factory = owner.getMethod(FACTORY_METHOD);
            Object result = factory.invoke(null);
            if (!(result instanceof ExecutorService)) {
                throw new UnsupportedOperationException(
                    "Virtual-thread factory returned an unexpected type");
            }
            return (ExecutorService) result;
        } catch (ClassNotFoundException error) {
            throw unavailable(error);
        } catch (NoSuchMethodException error) {
            throw unavailable(error);
        } catch (IllegalAccessException error) {
            throw unavailable(error);
        } catch (InvocationTargetException error) {
            throw unavailable(error);
        }
    }

    private static UnsupportedOperationException unavailable(Throwable cause) {
        return new UnsupportedOperationException(
            "Virtual threads require Java 21 or newer: " + cause.getMessage(), cause);
    }

    private static class PermitReleasingTask implements Runnable {

        private final Runnable body;
        private final Semaphore owner;

        PermitReleasingTask(Runnable bodyValue, Semaphore ownerValue) {
            this.body = bodyValue;
            this.owner = ownerValue;
        }

        public void run() {
            try {
                body.run();
            } finally {
                owner.release();
            }
        }
    }
}
