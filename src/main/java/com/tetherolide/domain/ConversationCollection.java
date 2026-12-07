package com.tetherolide.domain;

import java.util.UUID;

/** A named grouping of conversations; membership never owns the conversation. */
public class ConversationCollection {

    private UUID id;
    private String name;
    private long createdAt;
    private long updatedAt;
    private String metadataJson;

    public ConversationCollection() {
        this.id = Ids.newId();
        this.name = "";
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

    public String getName() {
        return name;
    }

    public void setName(String value) {
        this.name = value;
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
