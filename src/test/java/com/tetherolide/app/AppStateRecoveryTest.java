package com.tetherolide.app;

import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.storage.AgentRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies that startup records recovery notices without auto-resuming a run. */
public class AppStateRecoveryTest {

    @Test
    public void startupReportsInterruptedRunWithoutExecutingIt() throws Exception {
        Path root = Files.createTempDirectory("tetherolide-recovery-");
        Database database = new Database(root);
        database.migrate();
        AgentRepository repository = new AgentRepository(database);
        AgentRun run = new AgentRun();
        run.setState(AgentState.EXECUTING);
        run.setTask("recover on startup");
        repository.saveRun(run);
        Checkpoint checkpoint = new Checkpoint();
        checkpoint.setRunId(run.getId());
        checkpoint.setStateJson("{\"iteration\":2,\"staging\":\"tool\"}");
        checkpoint.setIdempotencyKey("key-2");
        repository.saveCheckpoint(checkpoint);
        database.close();

        AppState state = AppState.create(root);
        try {
            List<String> notices = state.getRecoveryNotices();
            Assertions.assertEquals(1, notices.size());
            Assertions.assertTrue(notices.get(0).contains(run.getId().toString()));
            Assertions.assertTrue(notices.get(0).contains("Skipped"));
            AgentRepository reopened = new AgentRepository(state.getDatabase());
            Assertions.assertEquals(AgentState.CANCELLED,
                reopened.loadRun(run.getId()).getState());
            List<AgentEvent> events = reopened.loadEvents(run.getId());
            Assertions.assertTrue(hasEvent(events, "recovery_skipped"));
            Assertions.assertEquals(0, state.getAgents().activeCount());
        } finally {
            state.close();
        }
    }

    private static boolean hasEvent(List<AgentEvent> events, String type) {
        for (int index = 0; index < events.size(); index++) {
            if (type.equals(events.get(index).getEventType())) {
                return true;
            }
        }
        return false;
    }
}
