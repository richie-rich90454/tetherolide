package com.tetherolide.platform;

/** Common task contract for every supported runtime profile. */
public interface TaskExecutor {

    /** Rejects with RejectedExecutionException when the bounded capacity is exhausted. */
    void submit(Runnable task);

    /** Stops accepting new tasks and lets accepted tasks finish. */
    void shutdown();

    /** Number of accepted tasks that have not completed yet. */
    int activeCount();

    /** Identifies this executor in diagnostics. */
    String name();
}
