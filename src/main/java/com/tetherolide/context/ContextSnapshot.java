package com.tetherolide.context;

import java.util.ArrayList;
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
    private final CachePlan cachePlan;
    private final List<String> fileSources;
    private final int duplicateFileContexts;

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
        this(prefixValue, messageValues, prefixTokenValue, totalTokenValue, dropped,
            exactCounts, summaryValue, retrieved, CachePlan.empty(),
            new ArrayList<String>(), 0);
    }

    public ContextSnapshot(String prefixValue, List<String> messageValues,
                           long prefixTokenValue, long totalTokenValue, int dropped,
                           boolean exactCounts, String summaryValue, int retrieved,
                           CachePlan cachePlanValue, List<String> fileSourceValues,
                           int duplicateFileValues) {
        this.prefix = prefixValue;
        this.messages = messageValues;
        this.prefixTokens = prefixTokenValue;
        this.totalTokens = totalTokenValue;
        this.droppedMessages = dropped;
        this.countsExact = exactCounts;
        this.summary = summaryValue == null ? "" : summaryValue;
        this.retrievedCount = retrieved;
        this.cachePlan = cachePlanValue == null ? CachePlan.empty() : cachePlanValue;
        this.fileSources = fileSourceValues == null
            ? new ArrayList<String>() : fileSourceValues;
        this.duplicateFileContexts = duplicateFileValues;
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

    /** Prefix reuse, invalidation reasons and estimated cache savings for this build. */
    public CachePlan getCachePlan() {
        return cachePlan;
    }

    /** Paths of file-backed context blocks that were kept, in inclusion order. */
    public List<String> getFileSources() {
        return fileSources;
    }

    /** File blocks dropped because path and content hash already appeared. */
    public int getDuplicateFileContexts() {
        return duplicateFileContexts;
    }
}
