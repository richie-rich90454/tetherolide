package com.tetherolide.agent;

import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.Checkpoint;
import com.tetherolide.storage.AgentRepository;
import com.tetherolide.storage.Database;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Saving the same idempotency key twice must not create a second checkpoint. */
public class CheckpointIdempotencyTest {

    public CheckpointIdempotencyTest() {
    }

    @Test
    public void repeatedIdempotencyKeyUpdatesTheSameCheckpoint() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-checkpoint-");
        Database database = new Database(directory);
        try {
            database.migrate();
            AgentRepository repository = new AgentRepository(database);
            AgentRun run = new AgentRun();
            repository.saveRun(run);
            Checkpoint first = new Checkpoint();
            first.setRunId(run.getId());
            first.setIdempotencyKey("same-key");
            first.setStateJson("{\"iteration\":1}");
            repository.saveCheckpoint(first);
            Checkpoint second = new Checkpoint();
            second.setRunId(run.getId());
            second.setIdempotencyKey("same-key");
            second.setStateJson("{\"iteration\":2}");
            repository.saveCheckpoint(second);

            Assertions.assertEquals(first.getId(), second.getId());
            Assertions.assertEquals(first.getSequence(), second.getSequence());
            Checkpoint latest = repository.loadLatestCheckpoint(run.getId());
            Assertions.assertNotNull(latest);
            Assertions.assertEquals("{\"iteration\":2}", latest.getStateJson());
        } finally {
            database.close();
            deleteTree(directory);
        }
    }

    private static void deleteTree(Path path) throws IOException {
        File file = path.toFile();
        File[] children = file.listFiles();
        if (children != null) {
            for (int index = 0; index < children.length; index++) {
                deleteTree(children[index].toPath());
            }
        }
        if (!file.delete()) {
            file.deleteOnExit();
        }
    }
}
