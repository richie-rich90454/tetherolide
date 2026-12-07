package com.tetherolide.domain;

import java.util.ArrayList;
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

    /**
     * Optional artifact persistence. Small in-memory stores keep this default,
     * which reports that the artifact was not stored, so the engine stays
     * usable without a database.
     */
    default boolean saveArtifact(Artifact artifact) {
        return false;
    }

    /** Optional artifact read; the default store holds none. */
    default List<Artifact> loadArtifacts(UUID runId, int limit) {
        return new ArrayList<Artifact>();
    }

    /** One bounded output produced during a run, such as a written file. */
    class Artifact {

        private UUID id;
        private UUID runId;
        private String artifactType;
        private String name;
        private String storageKey;
        private String mediaType;
        private long sizeBytes;
        private byte[] sha256;
        private String metadataJson;
        private long createdAt;

        public Artifact() {
            this.id = Ids.newId();
            this.artifactType = "output";
            this.name = "";
            this.storageKey = "";
            this.mediaType = "text/plain";
            this.metadataJson = "{}";
            this.createdAt = System.currentTimeMillis();
        }

        public UUID getId() {
            return id;
        }

        public void setId(UUID value) {
            this.id = value;
        }

        public UUID getRunId() {
            return runId;
        }

        public void setRunId(UUID value) {
            this.runId = value;
        }

        public String getArtifactType() {
            return artifactType;
        }

        public void setArtifactType(String value) {
            this.artifactType = value;
        }

        public String getName() {
            return name;
        }

        public void setName(String value) {
            this.name = value;
        }

        public String getStorageKey() {
            return storageKey;
        }

        public void setStorageKey(String value) {
            this.storageKey = value;
        }

        public String getMediaType() {
            return mediaType;
        }

        public void setMediaType(String value) {
            this.mediaType = value;
        }

        public long getSizeBytes() {
            return sizeBytes;
        }

        public void setSizeBytes(long value) {
            this.sizeBytes = value;
        }

        public byte[] getSha256() {
            return sha256;
        }

        public void setSha256(byte[] value) {
            this.sha256 = value;
        }

        public String getMetadataJson() {
            return metadataJson;
        }

        public void setMetadataJson(String value) {
            this.metadataJson = value;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long value) {
            this.createdAt = value;
        }
    }
}
