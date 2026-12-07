package com.tetherolide.usage;

/** Folded counters for one group (a model, a provider, a conversation, or the total). */
public final class UsageBucket implements Comparable<UsageBucket> {

    private final String label;
    private long requests;
    private long promptTokens;
    private long completionTokens;
    private long cachedTokens;
    private long cacheCreationTokens;
    private long uncachedTokens;

    public UsageBucket(String labelValue) {
        this.label = labelValue == null ? "" : labelValue;
    }

    void add(UsageRecord record) {
        requests += record.getRequests();
        promptTokens += record.getPromptTokens();
        completionTokens += record.getCompletionTokens();
        cachedTokens += record.getCachedTokens();
        cacheCreationTokens += record.getCacheCreationTokens();
        uncachedTokens += record.getUncachedTokens();
    }

    public String getLabel() {
        return label;
    }

    public long getRequests() {
        return requests;
    }

    public long getPromptTokens() {
        return promptTokens;
    }

    public long getCompletionTokens() {
        return completionTokens;
    }

    public long getCachedTokens() {
        return cachedTokens;
    }

    public long getCacheCreationTokens() {
        return cacheCreationTokens;
    }

    public long getUncachedTokens() {
        return uncachedTokens;
    }

    public long getTotalTokens() {
        return promptTokens + completionTokens;
    }

    /** Largest spend first, then label, so the tables read top-down by cost. */
    public int compareTo(UsageBucket other) {
        if (this.getTotalTokens() != other.getTotalTokens()) {
            return this.getTotalTokens() > other.getTotalTokens() ? -1 : 1;
        }
        return this.label.compareToIgnoreCase(other.label);
    }
}
