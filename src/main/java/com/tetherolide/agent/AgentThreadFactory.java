package com.tetherolide.agent;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/** Bounded, identifiable threads for native agent execution. */
public class AgentThreadFactory implements ThreadFactory {

    private final AtomicInteger counter = new AtomicInteger(1);

    public Thread newThread(Runnable body) {
        Thread thread = new Thread(body, "tetherolide-agent-" + counter.getAndIncrement());
        thread.setDaemon(true);
        return thread;
    }
}
