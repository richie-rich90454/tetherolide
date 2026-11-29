package com.tetherolide.domain;

import java.util.List;
import java.util.UUID;

/** Persistence contract shared by the agent engine and the storage layer. */
public interface AgentStore {

    void saveRun(AgentRun run);

    AgentRun loadRun(UUID runId);

    List<AgentRun> loadResumableRuns();

    void appendEvent(AgentEvent event);

    List<AgentEvent> loadEvents(UUID runId);

    void saveCheckpoint(Checkpoint checkpoint);

    Checkpoint loadLatestCheckpoint(UUID runId);
}
