package com.tetherolide.context;

import java.util.ArrayList;
import java.util.List;

/**
 * What the prefix cache can reuse for one build: the current prefix signature, the
 * components that differ from the previous snapshot, and why the prefix was
 * invalidated. Savings are reported in tokens because provider pricing is not
 * known here; {@link #isPricingKnown()} stays false.
 */
public class CachePlan {

    private final String prefixSignature;
    private final List<String> changedComponents;
    private final List<String> invalidationReasons;
    private final long cacheReadTokens;
    private final long estimatedSavingsTokens;
    private final boolean pricingKnown;

    public CachePlan(String signature, List<String> changed, List<String> reasons,
                     long cacheRead, long estimatedSavings, boolean pricingKnownValue) {
        this.prefixSignature = signature == null ? "" : signature;
        this.changedComponents = changed == null ? new ArrayList<String>() : changed;
        this.invalidationReasons = reasons == null ? new ArrayList<String>() : reasons;
        this.cacheReadTokens = cacheRead;
        this.estimatedSavingsTokens = estimatedSavings;
        this.pricingKnown = pricingKnownValue;
    }

    public static CachePlan empty() {
        return new CachePlan("", new ArrayList<String>(), new ArrayList<String>(),
            0L, 0L, false);
    }

    public String getPrefixSignature() {
        return prefixSignature;
    }

    public List<String> getChangedComponents() {
        return changedComponents;
    }

    public List<String> getInvalidationReasons() {
        return invalidationReasons;
    }

    /** Tokens the provider could serve from cache; zero when the prefix changed. */
    public long getCacheReadTokens() {
        return cacheReadTokens;
    }

    /** Tokens saved at full price; equal to the cached tokens while pricing is unknown. */
    public long getEstimatedSavingsTokens() {
        return estimatedSavingsTokens;
    }

    public boolean isPricingKnown() {
        return pricingKnown;
    }

    public boolean isPrefixReused() {
        return cacheReadTokens > 0L;
    }

    public boolean hasChanges() {
        return changedComponents.size() > 0;
    }
}
