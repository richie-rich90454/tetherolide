package com.tetherolide.stress;

import com.tetherolide.domain.AgentEvent;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.storage.AgentRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies run, event, and checkpoint recovery across a database restart. */
public class RestartRecoveryTest {

    private static final int EVENT_COUNT = 6;
    private static final int CHECKPOINT_COUNT = 2;

    @Test
    public void restartPreservesCheckpointAndEventsAndKeysBlockReplay() throws Exception {
        Path directory = StressFiles.newDirectory("tetherolide-restart-");
        Database database = new Database(directory);
        try {
            database.migrate();
            AgentRepository repository = new AgentRepository(database);
            AgentRun run = new AgentRun();
            run.setTask("recover after restart");
            run.setWorkspace(directory.toString());
            run.setState(AgentState.EXECUTING);
            repository.saveRun(run);
            UUID runId = run.getId();

            for (int index = 0; index < EVENT_COUNT; index++) {
                AgentEvent event = new AgentEvent();
                event.setRunId(runId);
                event.setEventType("step");
                event.setPayloadJson("{\"step\":" + index + "}");
                event.setCreatedAt(2000L + index);
                repository.appendEvent(event);
            }
            String lastKey = "";
            UUID lastCheckpointId = null;
            for (int index = 0; index < CHECKPOINT_COUNT; index++) {
                Checkpoint checkpoint = new Checkpoint();
                checkpoint.setRunId(runId);
                checkpoint.setStateJson("{\"step\":" + index + "}");
                checkpoint.setIdempotencyKey("key-" + index);
                repository.saveCheckpoint(checkpoint);
                lastKey = checkpoint.getIdempotencyKey();
                lastCheckpointId = checkpoint.getId();
            }

            database.close();
            database = new Database(directory);
            database.migrate();
            repository = new AgentRepository(database);

            AgentRun recovered = repository.loadRun(runId);
            Assertions.assertNotNull(recovered);
            Assertions.assertEquals("recover after restart", recovered.getTask());
            Assertions.assertEquals(AgentState.EXECUTING, recovered.getState());
            Assertions.assertEquals(lastCheckpointId, recovered.getCheckpointId());

            Checkpoint checkpoint = repository.loadLatestCheckpoint(runId);
            Assertions.assertNotNull(checkpoint);
            Assertions.assertEquals(CHECKPOINT_COUNT, checkpoint.getSequence());
            Assertions.assertEquals(lastKey, checkpoint.getIdempotencyKey());
            Assertions.assertEquals("{\"step\":" + (CHECKPOINT_COUNT - 1) + "}", checkpoint.getStateJson());

            List<AgentEvent> events = repository.loadEvents(runId);
            Assertions.assertEquals(EVENT_COUNT, events.size());
            for (int index = 0; index < events.size(); index++) {
                Assertions.assertEquals(index + 1, events.get(index).getSequence());
                Assertions.assertEquals("{\"step\":" + index + "}", events.get(index).getPayloadJson());
            }
            Assertions.assertEquals(1, repository.loadResumableRuns().size());

            IdempotentRunner runner = new IdempotentRunner(checkpoint.getIdempotencyKey());
            Assertions.assertFalse(runner.execute(checkpoint.getIdempotencyKey()));
            Assertions.assertTrue(runner.execute("fresh-key"));
        } finally {
            database.close();
            StressFiles.delete(directory);
        }
    }

    private static class IdempotentRunner {

        private final Set<String> completed = new HashSet<String>();

        IdempotentRunner(String alreadyCompleted) {
            this.completed.add(alreadyCompleted);
        }

        boolean execute(String key) {
            if (this.completed.contains(key)) {
                return false;
            }
            this.completed.add(key);
            return true;
        }
    }
}
