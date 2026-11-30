package com.tetherolide.context;

import java.util.List;

/** An immutable context assembly result with a cacheable stable prefix. */
public class ContextSnapshot {

    private final String prefix;
    private final List<String> messages;
    private final long prefixTokens;
    private final long totalTokens;
    private final int droppedMessages;
    private final boolean countsExact;
    private final String summary;
    private final int retrievedCount;

    public ContextSnapshot(String prefixValue, List<String> messageValues,
                           long prefixTokenValue, long totalTokenValue, int dropped) {
        this(prefixValue, messageValues, prefixTokenValue, totalTokenValue, dropped, false);
    }

    public ContextSnapshot(String prefixValue, List<String> messageValues,
                           long prefixTokenValue, long totalTokenValue, int dropped,
                           boolean exactCounts) {
        this(prefixValue, messageValues, prefixTokenValue, totalTokenValue, dropped,
            exactCounts, "", 0);
    }

    public ContextSnapshot(String prefixValue, List<String> messageValues,
                           long prefixTokenValue, long totalTokenValue, int dropped,
                           boolean exactCounts, String summaryValue, int retrieved) {
        this.prefix = prefixValue;
        this.messages = messageValues;
        this.prefixTokens = prefixTokenValue;
        this.totalTokens = totalTokenValue;
        this.droppedMessages = dropped;
        this.countsExact = exactCounts;
        this.summary = summaryValue == null ? "" : summaryValue;
        this.retrievedCount = retrieved;
    }

    public String getPrefix() {
        return prefix;
    }

    public List<String> getMessages() {
        return messages;
    }

    public long getPrefixTokens() {
        return prefixTokens;
    }

    public long getTotalTokens() {
        return totalTokens;
    }

    public int getDroppedMessages() {
        return droppedMessages;
    }

    public boolean isCountsExact() {
        return countsExact;
    }

    public String getSummary() {
        return summary;
    }

    public int getRetrievedCount() {
        return retrievedCount;
    }
}
