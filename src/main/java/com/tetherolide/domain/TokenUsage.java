package com.tetherolide.domain;

/** Provider-reported token accounting, including cache counters. */
public class TokenUsage {

    private long promptTokens;
    private long completionTokens;
    private long cachedTokens;
    private long cacheCreationTokens;

    public long getPromptTokens() {
        return promptTokens;
    }

    public void setPromptTokens(long value) {
        this.promptTokens = value;
    }

    public long getCompletionTokens() {
        return completionTokens;
    }

    public void setCompletionTokens(long value) {
        this.completionTokens = value;
    }

    public long getCachedTokens() {
        return cachedTokens;
    }

    public void setCachedTokens(long value) {
        this.cachedTokens = value;
    }

    public long getCacheCreationTokens() {
        return cacheCreationTokens;
    }

    public void setCacheCreationTokens(long value) {
        this.cacheCreationTokens = value;
    }

    public long getTotalTokens() {
        return promptTokens + completionTokens;
    }
}
