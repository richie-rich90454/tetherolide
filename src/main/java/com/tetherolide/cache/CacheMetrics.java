package com.tetherolide.cache;

import com.tetherolide.domain.TokenUsage;

/** Aggregates provider-reported prompt-cache counters without claiming retention. */
public class CacheMetrics {

    private long requests;
    private long cachedTokens;
    private long uncachedTokens;
    private long cacheCreationTokens;
    private long completionTokens;

    public synchronized void record(TokenUsage usage) {
        if (usage == null) {
            return;
        }
        requests++;
        cachedTokens += usage.getCachedTokens();
        cacheCreationTokens += usage.getCacheCreationTokens();
        completionTokens += usage.getCompletionTokens();
        long uncached = usage.getPromptTokens() - usage.getCachedTokens()
            - usage.getCacheCreationTokens();
        if (uncached > 0) {
            uncachedTokens += uncached;
        }
    }

    public synchronized long getRequests() {
        return requests;
    }

    public synchronized long getCachedTokens() {
        return cachedTokens;
    }

    public synchronized long getUncachedTokens() {
        return uncachedTokens;
    }

    public synchronized long getCacheCreationTokens() {
        return cacheCreationTokens;
    }

    public synchronized long getCompletionTokens() {
        return completionTokens;
    }

    public synchronized double hitRate() {
        long total = cachedTokens + uncachedTokens;
        if (total == 0) {
            return 0.0;
        }
        return (double) cachedTokens / (double) total;
    }
}
