package com.tetherolide.agent.subagent;

import com.tetherolide.agent.AgentListener;
import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import java.util.UUID;

/** Named agent listener that turns one child run into one subagent result. */
public class ChildAgentListener implements AgentListener {

    private final ChildHandle handle;
    private final SubagentManager manager;
    private final StringBuilder output = new StringBuilder();

    public ChildAgentListener(ChildHandle handleValue, SubagentManager managerValue) {
        this.handle = handleValue;
        this.manager = managerValue;
    }

    public void onEvent(AgentEvent event) {
    }

    public void onState(AgentRun run) {
        SubagentListener listener = handle.getListener();
        if (listener != null) {
            listener.onProgress(childRunId(), run.getState());
        }
    }

    public void onOutput(String text) {
        if (text != null) {
            output.append(text);
        }
    }

    public void onComplete(AgentRun run) {
        complete(run, null);
    }

    public void onError(String message) {
        complete(handle.getRun(), message);
    }

    private void complete(AgentRun run, String message) {
        SubagentResult result = new SubagentResult();
        result.setChildRunId(childRunId());
        SubagentRequest request = handle.getRequest();
        result.setTask(request == null || request.getTask() == null ? "" : request.getTask());
        result.setOutput(output.toString());
        AgentRun effective = run == null ? handle.getRun() : run;
        if (effective != null) {
            result.setCheckpointId(effective.getCheckpointId());
        }
        if (message != null) {
            result.setState(effective != null && effective.getState() == AgentState.CANCELLED
                ? AgentState.CANCELLED : AgentState.FAILED);
            result.setError(message);
        } else if (effective != null) {
            result.setState(effective.getState());
        } else {
            result.setState(AgentState.FAILED);
            result.setError("No final state was reported");
        }
        manager.complete(handle, result);
    }

    private UUID childRunId() {
        AgentRun run = handle.getRun();
        return run == null ? null : run.getId();
    }
}
