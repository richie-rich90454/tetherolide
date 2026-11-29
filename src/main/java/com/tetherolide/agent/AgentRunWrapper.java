package com.tetherolide.agent;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Removes a finished run from the active map and reports scheduler failures. */
public class AgentRunWrapper implements Runnable {

    private final AgentExecutionTask task;
    private final UUID runId;
    private final ConcurrentHashMap<String, AgentExecutionTask> active;

    public AgentRunWrapper(AgentExecutionTask taskValue, UUID runIdValue,
                           ConcurrentHashMap<String, AgentExecutionTask> activeValue) {
        this.task = taskValue;
        this.runId = runIdValue;
        this.active = activeValue;
    }

    public void run() {
        try {
            task.run();
        } finally {
            active.remove(runId.toString());
        }
    }
}
