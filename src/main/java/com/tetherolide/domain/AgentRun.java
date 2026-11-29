package com.tetherolide.domain;

import java.util.UUID;

/** Materialized state of one agent execution. */
public class AgentRun {

    private UUID id;
    private UUID parentRunId;
    private String workspace;
    private UUID providerAccountId;
    private String modelId;
    private String harnessId;
    private String task;
    private AgentState state;
    private UUID checkpointId;
    private long createdAt;
    private long updatedAt;
    private String metadataJson;

    public AgentRun() {
        this.id = Ids.newId();
        this.harnessId = "native";
        this.state = AgentState.CREATED;
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
        this.metadataJson = "{}";
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID value) {
        this.id = value;
    }

    public UUID getParentRunId() {
        return parentRunId;
    }

    public void setParentRunId(UUID value) {
        this.parentRunId = value;
    }

    public String getWorkspace() {
        return workspace;
    }

    public void setWorkspace(String value) {
        this.workspace = value;
    }

    public UUID getProviderAccountId() {
        return providerAccountId;
    }

    public void setProviderAccountId(UUID value) {
        this.providerAccountId = value;
    }

    public String getModelId() {
        return modelId;
    }

    public void setModelId(String value) {
        this.modelId = value;
    }

    public String getHarnessId() {
        return harnessId;
    }

    public void setHarnessId(String value) {
        this.harnessId = value;
    }

    public String getTask() {
        return task;
    }

    public void setTask(String value) {
        this.task = value;
    }

    public AgentState getState() {
        return state;
    }

    public void setState(AgentState value) {
        this.state = value;
    }

    public UUID getCheckpointId() {
        return checkpointId;
    }

    public void setCheckpointId(UUID value) {
        this.checkpointId = value;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long value) {
        this.createdAt = value;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long value) {
        this.updatedAt = value;
    }

    public String getMetadataJson() {
        return metadataJson;
    }

    public void setMetadataJson(String value) {
        this.metadataJson = value;
    }
}
