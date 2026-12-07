package com.tetherolide.storage;

import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies the resumable-run query honors a limit without changing order. */
public final class AgentRepositoryLimitTest {

    private Path directory;
    private Database database;
    private AgentRepository agents;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-agent-limit-");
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
    public void limitedQueryReturnsTheSameOrderedPrefix() {
        long base = 1000L;
        for (int index = 0; index < 5; index++) {
            AgentRun run = new AgentRun();
            run.setState(AgentState.EXECUTING);
            run.setTask("run-" + index);
            run.setUpdatedAt(base + index);
            this.agents.saveRun(run);
        }

        List<AgentRun> all = this.agents.loadResumableRuns();
        Assertions.assertEquals(5, all.size());

        List<AgentRun> limited = this.agents.loadResumableRuns(2);
        Assertions.assertEquals(2, limited.size());
        Assertions.assertEquals(all.get(0).getId(), limited.get(0).getId());
        Assertions.assertEquals(all.get(1).getId(), limited.get(1).getId());
        Assertions.assertEquals("run-4", limited.get(0).getTask());
        Assertions.assertEquals("run-3", limited.get(1).getTask());
    }

    @Test
    public void nonPositiveLimitSkipsTheQuery() {
        AgentRun run = new AgentRun();
        run.setState(AgentState.EXECUTING);
        this.agents.saveRun(run);

        Assertions.assertEquals(0, this.agents.loadResumableRuns(0).size());
        Assertions.assertEquals(0, this.agents.loadResumableRuns(-1).size());
        Assertions.assertEquals(1, this.agents.loadResumableRuns().size());
    }
}
