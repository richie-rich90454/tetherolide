package com.tetherolide.domain;

import java.util.UUID;

/** An append-only event in an agent run. */
public class AgentEvent {

    private UUID id;
    private UUID runId;
    private long sequence;
    private String eventType;
    private int eventVersion;
    private String payloadJson;
    private long createdAt;

    public AgentEvent() {
        this.id = Ids.newId();
        this.eventType = "info";
        this.eventVersion = 1;
        this.payloadJson = "{}";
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

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String value) {
        this.eventType = value;
    }

    public int getEventVersion() {
        return eventVersion;
    }

    public void setEventVersion(int value) {
        this.eventVersion = value;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public void setPayloadJson(String value) {
        this.payloadJson = value;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long value) {
        this.createdAt = value;
    }
}
