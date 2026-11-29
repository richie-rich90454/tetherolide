package com.tetherolide.agent.subagent;

import com.tetherolide.agent.AgentExecutionTask;
import java.util.UUID;

/** Named cleanup wrapper that finalizes a child after an unexpected exit. */
public class SubagentRunWrapper implements Runnable {

    private final AgentExecutionTask task;
    private final SubagentManager manager;
    private final UUID runId;

    public SubagentRunWrapper(AgentExecutionTask taskValue, SubagentManager managerValue,
                              UUID runIdValue) {
        this.task = taskValue;
        this.manager = managerValue;
        this.runId = runIdValue;
    }

    public void run() {
        try {
            task.run();
        } finally {
            manager.onRunFinished(runId);
        }
    }
}
