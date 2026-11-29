package com.tetherolide.domain;

import java.util.UUID;

/** A consistent, recoverable snapshot of an agent run. */
public class Checkpoint {

    private UUID id;
    private UUID runId;
    private long sequence;
    private String stateJson;
    private String idempotencyKey;
    private long createdAt;

    public Checkpoint() {
        this.id = Ids.newId();
        this.stateJson = "{}";
        this.idempotencyKey = "";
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

    public long getSequence() {
        return sequence;
    }

    public void setSequence(long value) {
        this.sequence = value;
    }

    public String getStateJson() {
        return stateJson;
    }

    public void setStateJson(String value) {
        this.stateJson = value;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String value) {
        this.idempotencyKey = value;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long value) {
        this.createdAt = value;
    }
}
