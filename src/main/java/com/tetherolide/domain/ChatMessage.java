package com.tetherolide.domain;

import java.util.UUID;

/** One stored message. Typed content parts are carried in contentJson. */
public class ChatMessage {

    private UUID id;
    private UUID conversationId;
    private long sequence;
    private UUID parentMessageId;
    private String role;
    private String text;
    private int contentVersion;
    private String contentJson;
    private long createdAt;

    public ChatMessage() {
        this.id = Ids.newId();
        this.conversationId = null;
        this.role = "user";
        this.text = "";
        this.contentVersion = 1;
        this.contentJson = "{}";
        this.createdAt = System.currentTimeMillis();
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID value) {
        this.id = value;
    }

    public UUID getConversationId() {
        return conversationId;
    }

    public void setConversationId(UUID value) {
        this.conversationId = value;
    }

    public long getSequence() {
        return sequence;
    }

    public void setSequence(long value) {
        this.sequence = value;
    }

    public UUID getParentMessageId() {
        return parentMessageId;
    }

    public void setParentMessageId(UUID value) {
        this.parentMessageId = value;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String value) {
        this.role = value;
    }

    public String getText() {
        return text;
    }

    public void setText(String value) {
        this.text = value;
    }

    public int getContentVersion() {
        return contentVersion;
    }

    public void setContentVersion(int value) {
        this.contentVersion = value;
    }

    public String getContentJson() {
        return contentJson;
    }

    public void setContentJson(String value) {
        this.contentJson = value;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long value) {
        this.createdAt = value;
    }
}
