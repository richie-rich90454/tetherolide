package com.tetherolide.search;

import java.util.UUID;

/** One ranked search result with a bounded text snippet. */
public final class SearchHit {

    private UUID messageId;
    private UUID conversationId;
    private String role;
    private String snippet;
    private double score;
    private long createdAt;

    public SearchHit() {
        this.messageId = null;
        this.conversationId = null;
        this.role = "";
        this.snippet = "";
        this.score = 0.0;
        this.createdAt = 0L;
    }

    public SearchHit(UUID messageIdValue, UUID conversationIdValue, String roleValue,
            String snippetValue, double scoreValue, long createdAtValue) {
        this.messageId = messageIdValue;
        this.conversationId = conversationIdValue;
        this.role = roleValue;
        this.snippet = snippetValue;
        this.score = scoreValue;
        this.createdAt = createdAtValue;
    }

    public UUID getMessageId() {
        return this.messageId;
    }

    public void setMessageId(UUID value) {
        this.messageId = value;
    }

    public UUID getConversationId() {
        return this.conversationId;
    }

    public void setConversationId(UUID value) {
        this.conversationId = value;
    }

    public String getRole() {
        return this.role;
    }

    public void setRole(String value) {
        this.role = value;
    }

    public String getSnippet() {
        return this.snippet;
    }

    public void setSnippet(String value) {
        this.snippet = value;
    }

    public double getScore() {
        return this.score;
    }

    public void setScore(double value) {
        this.score = value;
    }

    public long getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(long value) {
        this.createdAt = value;
    }
}
