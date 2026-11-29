package com.tetherolide.agent.subagent;

import com.tetherolide.domain.AgentState;
import java.util.UUID;

/** Named callback for child progress and completion; failures arrive as results. */
public interface SubagentListener {

    void onProgress(UUID childRunId, AgentState state);

    void onComplete(SubagentResult result);
}
