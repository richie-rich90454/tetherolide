package com.tetherolide.domain;

import java.util.UUID;

/** A chat conversation with independent lifecycle flags. */
public class Conversation {

    private UUID id;
    private String mode;
    private String title;
    private long createdAt;
    private long updatedAt;
    private boolean pinned;
    private boolean archived;
    private String metadataJson;

    public Conversation() {
        this.id = Ids.newId();
        this.mode = "chat";
        this.title = "New conversation";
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

    public String getMode() {
        return mode;
    }

    public void setMode(String value) {
        this.mode = value;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String value) {
        this.title = value;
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

    public boolean isPinned() {
        return pinned;
    }

    public void setPinned(boolean value) {
        this.pinned = value;
    }

    public boolean isArchived() {
        return archived;
    }

    public void setArchived(boolean value) {
        this.archived = value;
    }

    public String getMetadataJson() {
        return metadataJson;
    }

    public void setMetadataJson(String value) {
        this.metadataJson = value;
    }
}
