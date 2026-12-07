package com.tetherolide.cache;

import com.tetherolide.domain.TokenUsage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests cache counter aggregation, hit rate, savings and bounded invalidation reasons. */
public class CacheMetricsAggregationTest {

    private static TokenUsage usage(long prompt, long cached, long creation, long completion) {
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(prompt);
        usage.setCachedTokens(cached);
        usage.setCacheCreationTokens(creation);
        usage.setCompletionTokens(completion);
        return usage;
    }

    @Test
    public void countersAggregateAcrossRequests() {
        CacheMetrics metrics = new CacheMetrics();
        metrics.record(usage(100, 60, 10, 20));
        metrics.record(usage(50, 40, 5, 10));

        Assertions.assertEquals(2, metrics.getRequests());
        Assertions.assertEquals(100, metrics.getCacheReadTokens());
        Assertions.assertEquals(100, metrics.getCachedTokens());
        Assertions.assertEquals(15, metrics.getCacheCreationTokens());
        Assertions.assertEquals(35, metrics.getUncachedTokens());
        Assertions.assertEquals(30, metrics.getCompletionTokens());
        Assertions.assertTrue(Math.abs(metrics.hitRate() - (100.0 / 135.0)) < 0.0001);
    }

    @Test
    public void hitRateIsZeroWithoutRequests() {
        CacheMetrics metrics = new CacheMetrics();
        Assertions.assertEquals(0, metrics.getRequests());
        Assertions.assertEquals(0.0, metrics.hitRate());
    }

    @Test
    public void estimatedSavingsEqualTokensReadFromCache() {
        CacheMetrics metrics = new CacheMetrics();
        metrics.record(usage(100, 60, 10, 20));
        metrics.record(usage(50, 40, 5, 10));

        Assertions.assertEquals(metrics.getCacheReadTokens(),
            metrics.getEstimatedSavingsTokens());
        Assertions.assertEquals(100, metrics.getEstimatedSavingsTokens());
        Assertions.assertFalse(metrics.isPricingKnown());
    }

    @Test
    public void invalidationReasonsAreBoundedAndReplaced() {
        CacheMetrics metrics = new CacheMetrics();
        List<String> many = new ArrayList<String>();
        for (int index = 0; index < 20; index++) {
            many.add("reason " + index);
        }
        metrics.recordInvalidation(many);

        List<String> kept = metrics.getLastInvalidationReasons();
        Assertions.assertEquals(CacheMetrics.MAX_INVALIDATION_REASONS, kept.size());
        Assertions.assertEquals("reason 0", kept.get(0));

        List<String> fewer = new ArrayList<String>();
        fewer.add("only reason");
        metrics.recordInvalidation(fewer);
        Assertions.assertEquals(1, metrics.getLastInvalidationReasons().size());
        Assertions.assertEquals("only reason", metrics.getLastInvalidationReasons().get(0));

        metrics.recordInvalidation(null);
        Assertions.assertTrue(metrics.getLastInvalidationReasons().isEmpty());
    }
}
