package com.tetherolide.ui.components;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/** Named daemon threads for background UI work. */
public class UiThreadFactory implements ThreadFactory {

    private final AtomicInteger counter = new AtomicInteger(1);
    private final String prefix;

    public UiThreadFactory(String prefixValue) {
        this.prefix = prefixValue;
    }

    public Thread newThread(Runnable body) {
        Thread thread = new Thread(body, "tetherolide-" + prefix + "-" + counter.getAndIncrement());
        thread.setDaemon(true);
        return thread;
    }
}
