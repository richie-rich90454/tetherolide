package com.tetherolide.agent;

import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;

/** Named callback for agent progress; never invoked on a provider thread. */
public interface AgentListener {

    void onEvent(AgentEvent event);

    void onState(AgentRun run);

    void onOutput(String text);

    void onComplete(AgentRun run);

    void onError(String message);
}
