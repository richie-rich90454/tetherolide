package com.tetherolide.cache;

import com.tetherolide.domain.TokenUsage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests cache accounting with provider-reported counters. */
public class CacheMetricsTest {

    @Test
    public void hitRateUsesCachedAndUncachedTokensOnly() {
        CacheMetrics metrics = new CacheMetrics();
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(100);
        usage.setCachedTokens(60);
        usage.setCacheCreationTokens(10);
        usage.setCompletionTokens(20);
        metrics.record(usage);
        Assertions.assertEquals(1, metrics.getRequests());
        Assertions.assertEquals(60, metrics.getCachedTokens());
        Assertions.assertEquals(10, metrics.getCacheCreationTokens());
        Assertions.assertEquals(30, metrics.getUncachedTokens());
        Assertions.assertEquals(20, metrics.getCompletionTokens());
        Assertions.assertTrue(Math.abs(metrics.hitRate() - 0.6667) < 0.001);
    }

    @Test
    public void zeroUsageDoesNotProduceDivisionByZero() {
        CacheMetrics metrics = new CacheMetrics();
        metrics.record(null);
        Assertions.assertEquals(0.0, metrics.hitRate());
    }
}
