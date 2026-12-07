package com.tetherolide.storage;

import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentStore;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies artifact persistence, ordering, limits and the per-run cap. */
public final class AgentArtifactRepositoryTest {

    private Path directory;
    private Database database;
    private AgentRepository agents;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-artifact-");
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
    public void artifactsRoundTripWithMetadataAndOrder() throws Exception {
        AgentRun run = new AgentRun();
        this.agents.saveRun(run);

        AgentStore.Artifact first = artifact(run, "write_file", "out/a.txt", 1L);
        AgentStore.Artifact second = artifact(run, "write_file", "out/b.json", 2L);
        Assertions.assertTrue(this.agents.saveArtifact(first));
        Assertions.assertTrue(this.agents.saveArtifact(second));

        List<AgentStore.Artifact> loaded = this.agents.loadArtifacts(run.getId(), 10);
        Assertions.assertEquals(2, loaded.size());
        Assertions.assertEquals("out/a.txt", loaded.get(0).getName());
        Assertions.assertEquals("out/b.json", loaded.get(1).getName());
        Assertions.assertEquals(12L, loaded.get(0).getSizeBytes());
        Assertions.assertEquals("{\"bytes\":12}", loaded.get(0).getMetadataJson());
        Assertions.assertArrayEquals(sha256("payload"), loaded.get(0).getSha256());
    }

    @Test
    public void loadHonorsLimitAndRejectsNonPositive() {
        AgentRun run = new AgentRun();
        this.agents.saveRun(run);
        for (int index = 0; index < 3; index++) {
            this.agents.saveArtifact(artifact(run, "tool", "out/" + index + ".txt", index));
        }

        Assertions.assertEquals(2, this.agents.loadArtifacts(run.getId(), 2).size());
        Assertions.assertEquals(0, this.agents.loadArtifacts(run.getId(), 0).size());
        Assertions.assertEquals(0, this.agents.loadArtifacts(run.getId(), -1).size());
    }

    @Test
    public void perRunCapStopsFurtherInserts() {
        AgentRun run = new AgentRun();
        this.agents.saveRun(run);
        int accepted = 0;
        for (int index = 0; index < AgentRepository.MAX_ARTIFACTS_PER_RUN + 2; index++) {
            if (this.agents.saveArtifact(artifact(run, "tool", "out/" + index + ".txt", index))) {
                accepted++;
            }
        }

        Assertions.assertEquals(AgentRepository.MAX_ARTIFACTS_PER_RUN, accepted);
        Assertions.assertEquals(AgentRepository.MAX_ARTIFACTS_PER_RUN,
            this.agents.loadArtifacts(run.getId(), Integer.MAX_VALUE).size());
    }

    @Test
    public void artifactsAreScopedToTheirRun() {
        AgentRun first = new AgentRun();
        AgentRun second = new AgentRun();
        this.agents.saveRun(first);
        this.agents.saveRun(second);
        this.agents.saveArtifact(artifact(first, "tool", "out/first.txt", 1L));

        Assertions.assertEquals(1, this.agents.loadArtifacts(first.getId(), 10).size());
        Assertions.assertEquals(0, this.agents.loadArtifacts(second.getId(), 10).size());
    }

    private static AgentStore.Artifact artifact(AgentRun run, String type, String name,
                                                long createdAt) {
        AgentStore.Artifact artifact = new AgentStore.Artifact();
        artifact.setRunId(run.getId());
        artifact.setArtifactType(type);
        artifact.setName(name);
        artifact.setStorageKey(name);
        artifact.setMediaType(name.endsWith(".json") ? "application/json" : "text/plain");
        artifact.setSizeBytes(12L);
        artifact.setSha256(sha256("payload"));
        artifact.setMetadataJson("{\"bytes\":12}");
        artifact.setCreatedAt(createdAt);
        return artifact;
    }

    private static byte[] sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return digest.digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
