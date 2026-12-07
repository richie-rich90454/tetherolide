package com.tetherolide.cache;

import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests that cache key changes become honest, component-only invalidation reasons. */
public class CacheMetricsKeyPlanTest {

    @Test
    public void stableKeyRecordsNoInvalidationReasons() {
        CacheKeyPlan first = CacheKeyPlan.derive(null, "anthropic", "claude",
            "system", "tools", "workspace");
        CacheKeyPlan second = CacheKeyPlan.derive(first, "anthropic", "claude",
            "system", "tools", "workspace");
        CacheMetrics metrics = new CacheMetrics();

        metrics.recordKeyPlan(first);
        metrics.recordKeyPlan(second);

        Assertions.assertTrue(metrics.getLastInvalidationReasons().isEmpty());
    }

    @Test
    public void changedComponentIsRecordedByNameWithoutHashes() {
        CacheKeyPlan first = CacheKeyPlan.derive(null, "anthropic", "claude",
            "system", "tools", "workspace");
        CacheKeyPlan second = CacheKeyPlan.derive(first, "anthropic", "claude",
            "changed system", "tools", "workspace");
        CacheMetrics metrics = new CacheMetrics();

        metrics.recordKeyPlan(first);
        metrics.recordKeyPlan(second);

        List<String> reasons = metrics.getLastInvalidationReasons();
        Assertions.assertEquals(1, reasons.size());
        Assertions.assertTrue(reasons.get(0).contains(CacheKeyPlan.SYSTEM));
        Assertions.assertFalse(reasons.get(0).contains(
            first.getComponentHash(CacheKeyPlan.SYSTEM).substring(0, 12)));
        Assertions.assertFalse(reasons.get(0).toLowerCase().contains("retained"));
        Assertions.assertFalse(reasons.get(0).toLowerCase().contains("cache hit"));
    }

    @Test
    public void nullPlanClearsPreviousReasons() {
        CacheKeyPlan first = CacheKeyPlan.derive(null, "anthropic", "claude",
            "system", "tools", "workspace");
        CacheKeyPlan second = CacheKeyPlan.derive(first, "openai", "claude",
            "system", "tools", "workspace");
        CacheMetrics metrics = new CacheMetrics();
        metrics.recordKeyPlan(second);

        metrics.recordKeyPlan(null);

        Assertions.assertTrue(metrics.getLastInvalidationReasons().isEmpty());
    }
}
