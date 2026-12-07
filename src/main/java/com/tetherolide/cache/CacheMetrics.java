package com.tetherolide.cache;

import com.tetherolide.domain.TokenUsage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Aggregates provider-reported prompt-cache counters.
 *
 * <p>Counters are measurements, not guarantees. Server-side cache retention and
 * the achieved hit rate are controlled by the provider; Tetherolide only reports
 * what providers return. Estimated savings are token estimates (tokens served
 * from cache instead of being re-sent), not money: provider pricing is not known
 * here. Cache creation tokens are writes to the cache and are not counted as
 * savings.</p>
 */
public class CacheMetrics {

    /** Upper bound on stored prefix invalidation reasons so the list stays small. */
    public static final int MAX_INVALIDATION_REASONS = 8;

    private long requests;
    private long cachedTokens;
    private long uncachedTokens;
    private long cacheCreationTokens;
    private long completionTokens;
    private final List<String> lastInvalidationReasons = new ArrayList<String>();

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

    /**
     * Replaces the stored prefix invalidation reasons with the newest report.
     * Only the first {@link #MAX_INVALIDATION_REASONS} entries are kept.
     */
    public synchronized void recordInvalidation(List<String> reasons) {
        lastInvalidationReasons.clear();
        if (reasons == null) {
            return;
        }
        for (int index = 0; index < reasons.size()
                && lastInvalidationReasons.size() < MAX_INVALIDATION_REASONS; index++) {
            String reason = reasons.get(index);
            if (reason != null && reason.length() > 0) {
                lastInvalidationReasons.add(reason);
            }
        }
    }

    /**
     * Reports the changed components of a cache key plan as prefix invalidation
     * reasons. Only component names are kept, never instruction text or hashes.
     * An unchanged key reports nothing because nothing was invalidated. This is a
     * fingerprint of the request; it does not claim the provider retained a cache.
     */
    public synchronized void recordKeyPlan(CacheKeyPlan plan) {
        if (plan == null) {
            recordInvalidation(null);
            return;
        }
        ArrayList<String> reasons = new ArrayList<String>();
        List<String> changed = plan.getChangedComponents();
        for (int index = 0; index < changed.size(); index++) {
            reasons.add("prefix component changed: " + changed.get(index));
        }
        recordInvalidation(reasons);
    }

    public synchronized long getRequests() {
        return requests;
    }

    /** Tokens served from the prompt cache, as reported by the provider. */
    public synchronized long getCachedTokens() {
        return cachedTokens;
    }

    /** Same measurement as {@link #getCachedTokens()}, named for the cache-read counter. */
    public synchronized long getCacheReadTokens() {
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

    /**
     * Estimated tokens saved by reading a cached prefix instead of re-sending it.
     * This is a token estimate, not money; it equals the cache-read tokens.
     */
    public synchronized long getEstimatedSavingsTokens() {
        return cachedTokens;
    }

    /** False because this class knows token counts only, never provider prices. */
    public synchronized boolean isPricingKnown() {
        return false;
    }

    public synchronized double hitRate() {
        long total = cachedTokens + uncachedTokens;
        if (total == 0) {
            return 0.0;
        }
        return (double) cachedTokens / (double) total;
    }

    /** Most recent prefix invalidation reasons, in reported order, bounded in size. */
    public synchronized List<String> getLastInvalidationReasons() {
        return Collections.unmodifiableList(
            new ArrayList<String>(lastInvalidationReasons));
    }
}
