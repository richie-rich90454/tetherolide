package com.tetherolide.provider;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/** Names and daemonizes the shared provider worker threads. */
final class ProviderThreadFactory implements ThreadFactory {

    private final AtomicInteger counter = new AtomicInteger(1);

    public Thread newThread(Runnable work) {
        Thread thread = new Thread(work, "provider-worker-" + counter.getAndIncrement());
        thread.setDaemon(true);
        return thread;
    }
}
