package com.tetherolide.agent.subagent;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/** Identifiable daemon threads for bounded subagent execution. */
public class SubagentThreadFactory implements ThreadFactory {

    private final AtomicInteger counter = new AtomicInteger(1);

    public Thread newThread(Runnable body) {
        Thread thread = new Thread(body, "tetherolide-subagent-" + counter.getAndIncrement());
        thread.setDaemon(true);
        return thread;
    }
}
