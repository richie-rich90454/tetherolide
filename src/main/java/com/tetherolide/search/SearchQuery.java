package com.tetherolide.search;

import java.util.UUID;

/** Search criteria: text, filters, boolean mode, and a result window. */
public final class SearchQuery {

    private String text;
    private UUID conversationId;
    private String role;
    private long fromTime;
    private long toTime;
    private boolean allTermsRequired;
    private int limit;
    private int offset;

    public SearchQuery() {
        this.text = "";
        this.conversationId = null;
        this.role = null;
        this.fromTime = Long.MIN_VALUE;
        this.toTime = Long.MAX_VALUE;
        this.allTermsRequired = true;
        this.limit = 50;
        this.offset = 0;
    }

    public String getText() {
        return this.text;
    }

    public void setText(String value) {
        this.text = value == null ? "" : value;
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

    public long getFromTime() {
        return this.fromTime;
    }

    public void setFromTime(long value) {
        this.fromTime = value;
    }

    public long getToTime() {
        return this.toTime;
    }

    public void setToTime(long value) {
        this.toTime = value;
    }

    public boolean isAllTermsRequired() {
        return this.allTermsRequired;
    }

    public void setAllTermsRequired(boolean value) {
        this.allTermsRequired = value;
    }

    public int getLimit() {
        return this.limit;
    }

    public void setLimit(int value) {
        this.limit = value;
    }

    public int getOffset() {
        return this.offset;
    }

    public void setOffset(int value) {
        this.offset = value;
    }
}
