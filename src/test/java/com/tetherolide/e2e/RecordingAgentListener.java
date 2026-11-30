package com.tetherolide.e2e;

import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.agent.AgentListener;
import java.util.ArrayList;
import java.util.List;

/** Named agent listener that keeps events, state transitions and terminal outcome. */
final class RecordingAgentListener implements AgentListener {

    private final List<AgentEvent> events = new ArrayList<AgentEvent>();
    private final List<AgentState> states = new ArrayList<AgentState>();
    private final StringBuilder output = new StringBuilder();
    private volatile boolean complete;
    private volatile String error = "";

    public void onEvent(AgentEvent event) {
        events.add(event);
    }

    public void onState(AgentRun run) {
        if (run != null && run.getState() != null) {
            states.add(run.getState());
        }
    }

    public void onOutput(String text) {
        if (text != null) {
            output.append(text);
        }
    }

    public void onComplete(AgentRun run) {
        complete = true;
    }

    public void onError(String message) {
        error = message == null ? "" : message;
    }

    List<AgentEvent> getEvents() {
        return new ArrayList<AgentEvent>(events);
    }

    List<AgentState> getStates() {
        return new ArrayList<AgentState>(states);
    }

    String getOutput() {
        return output.toString();
    }

    boolean isComplete() {
        return complete;
    }

    String getError() {
        return error;
    }
}
