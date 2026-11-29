package com.tetherolide.storage;

import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.Checkpoint;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies agent run, append-only event, and checkpoint persistence. */
public final class AgentRepositoryTest {

    private Path directory;
    private Database database;
    private AgentRepository agents;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-agent-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.agents = new AgentRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void runRoundTripAndResumableFilterWork() {
        AgentRun run = new AgentRun();
        run.setState(AgentState.EXECUTING);
        run.setTask("Inspect repository");
        run.setWorkspace("workspace-one");
        this.agents.saveRun(run);

        AgentRun loaded = this.agents.loadRun(run.getId());
        Assertions.assertNotNull(loaded);
        Assertions.assertEquals(AgentState.EXECUTING, loaded.getState());
        Assertions.assertEquals("Inspect repository", loaded.getTask());
        Assertions.assertEquals("workspace-one", loaded.getWorkspace());

        List<AgentRun> resumable = this.agents.loadResumableRuns();
        Assertions.assertEquals(1, resumable.size());

        loaded.setState(AgentState.COMPLETED);
        this.agents.saveRun(loaded);
        Assertions.assertEquals(0, this.agents.loadResumableRuns().size());
    }

    @Test
    public void eventsAndCheckpointsUseMonotonicSequences() {
        AgentRun run = new AgentRun();
        run.setWorkspace("workspace-two");
        this.agents.saveRun(run);

        AgentEvent first = new AgentEvent();
        first.setRunId(run.getId());
        first.setEventType("started");
        AgentEvent second = new AgentEvent();
        second.setRunId(run.getId());
        second.setEventType("tool_call");
        this.agents.appendEvent(first);
        this.agents.appendEvent(second);

        Assertions.assertEquals(1L, first.getSequence());
        Assertions.assertEquals(2L, second.getSequence());
        List<AgentEvent> events = this.agents.loadEvents(run.getId());
        Assertions.assertEquals(2, events.size());
        Assertions.assertEquals("started", events.get(0).getEventType());
        Assertions.assertEquals("tool_call", events.get(1).getEventType());

        Checkpoint one = new Checkpoint();
        one.setRunId(run.getId());
        Checkpoint two = new Checkpoint();
        two.setRunId(run.getId());
        two.setStateJson("{\"step\":2}");
        this.agents.saveCheckpoint(one);
        this.agents.saveCheckpoint(two);

        Assertions.assertEquals(1L, one.getSequence());
        Assertions.assertEquals(2L, two.getSequence());
        Checkpoint latest = this.agents.loadLatestCheckpoint(run.getId());
        Assertions.assertNotNull(latest);
        Assertions.assertEquals(2L, latest.getSequence());
        Assertions.assertEquals("{\"step\":2}", latest.getStateJson());
    }
}
