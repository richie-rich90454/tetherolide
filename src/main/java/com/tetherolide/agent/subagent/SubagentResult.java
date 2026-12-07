package com.tetherolide.agent.subagent;

import com.tetherolide.domain.AgentState;
import java.util.UUID;

/** Final state of one child, including failure text and checkpoint reference. */
public class SubagentResult {

    private UUID childRunId;
    private String task;
    private String output;
    private AgentState state;
    private String error;
    private UUID checkpointId;

    public void setChildRunId(UUID value) {
        this.childRunId = value;
    }

    public UUID getChildRunId() {
        return childRunId;
    }

    public String getTask() {
        return task;
    }

    public void setTask(String value) {
        this.task = value;
    }

    public String getOutput() {
        return output;
    }

    public void setOutput(String value) {
        this.output = value;
    }

    public AgentState getState() {
        return state;
    }

    public void setState(AgentState value) {
        this.state = value;
    }

    public String getError() {
        return error;
    }

    public void setError(String value) {
        this.error = value;
    }

    public UUID getCheckpointId() {
        return checkpointId;
    }

    public void setCheckpointId(UUID value) {
        this.checkpointId = value;
    }
}
