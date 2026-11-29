package com.tetherolide.agent.subagent;

import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentStore;
import com.tetherolide.domain.Checkpoint;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** In-memory agent store that keeps run, event and checkpoint state per run. */
class MemoryAgentStore implements AgentStore {

    private final Map<UUID, AgentRun> runs = new HashMap<UUID, AgentRun>();
    private final Map<UUID, ArrayList<AgentEvent>> events =
        new HashMap<UUID, ArrayList<AgentEvent>>();
    private final Map<UUID, Checkpoint> checkpoints = new HashMap<UUID, Checkpoint>();

    public synchronized void saveRun(AgentRun run) {
        runs.put(run.getId(), run);
    }

    public synchronized AgentRun loadRun(UUID runId) {
        return runs.get(runId);
    }

    public synchronized List<AgentRun> loadResumableRuns() {
        return new ArrayList<AgentRun>(runs.values());
    }

    public synchronized void appendEvent(AgentEvent event) {
        ArrayList<AgentEvent> list = events.get(event.getRunId());
        if (list == null) {
            list = new ArrayList<AgentEvent>();
            events.put(event.getRunId(), list);
        }
        list.add(event);
    }

    public synchronized List<AgentEvent> loadEvents(UUID runId) {
        ArrayList<AgentEvent> list = events.get(runId);
        if (list == null) {
            return new ArrayList<AgentEvent>();
        }
        return new ArrayList<AgentEvent>(list);
    }

    public synchronized void saveCheckpoint(Checkpoint checkpoint) {
        checkpoints.put(checkpoint.getRunId(), checkpoint);
    }

    public synchronized Checkpoint loadLatestCheckpoint(UUID runId) {
        return checkpoints.get(runId);
    }

    synchronized int checkpointCount() {
        return checkpoints.size();
    }
}
