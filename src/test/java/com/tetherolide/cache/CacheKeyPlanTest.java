package com.tetherolide.cache;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests provider-specific cache key stability, change reasons and bounded size. */
public class CacheKeyPlanTest {

    @Test
    public void sameComponentsProduceTheSameKey() {
        CacheKeyPlan first = CacheKeyPlan.derive(null, "anthropic", "claude",
            "system", "tools", "workspace");
        CacheKeyPlan second = CacheKeyPlan.derive(null, "anthropic", "claude",
            "system", "tools", "workspace");

        Assertions.assertEquals(first.getKey(), second.getKey());
        Assertions.assertEquals(64, first.getKey().length());
        Assertions.assertEquals(CacheKeyPlan.COMPONENT_COUNT,
            first.getComponentHashes().size());
    }

    @Test
    public void changedComponentReportsNameAndHashes() {
        CacheKeyPlan first = CacheKeyPlan.derive(null, "anthropic", "claude",
            "system", "tools", "workspace");
        CacheKeyPlan second = CacheKeyPlan.derive(first, "anthropic", "claude",
            "different system", "tools", "workspace");

        Assertions.assertNotEquals(first.getKey(), second.getKey());
        Assertions.assertTrue(second.getChangedComponents().contains(CacheKeyPlan.SYSTEM));
        Assertions.assertEquals(1, second.getChangeReasons().size());
        String reason = second.getChangeReasons().get(0);
        Assertions.assertTrue(reason.contains("component system changed"));
        Assertions.assertTrue(reason.contains(
            first.getComponentHash(CacheKeyPlan.SYSTEM).substring(0, 12)));
        Assertions.assertTrue(reason.contains(
            second.getComponentHash(CacheKeyPlan.SYSTEM).substring(0, 12)));
        Assertions.assertFalse(second.isKeyReused());
    }

    @Test
    public void providerAndModelArePartOfTheKey() {
        CacheKeyPlan first = CacheKeyPlan.derive(null, "anthropic", "claude",
            "system", "tools", "workspace");
        CacheKeyPlan provider = CacheKeyPlan.derive(first, "openai", "claude",
            "system", "tools", "workspace");
        CacheKeyPlan model = CacheKeyPlan.derive(first, "anthropic", "other-model",
            "system", "tools", "workspace");

        Assertions.assertNotEquals(first.getKey(), provider.getKey());
        Assertions.assertNotEquals(first.getKey(), model.getKey());
        Assertions.assertTrue(provider.getChangedComponents().contains(CacheKeyPlan.PROVIDER));
        Assertions.assertTrue(model.getChangedComponents().contains(CacheKeyPlan.MODEL));
    }

    @Test
    public void unchangedKeyHasNoChangedComponents() {
        CacheKeyPlan first = CacheKeyPlan.derive(null, "anthropic", "claude",
            "system", "tools", "workspace");
        CacheKeyPlan second = CacheKeyPlan.derive(first, "anthropic", "claude",
            "system", "tools", "workspace");

        Assertions.assertEquals(first.getKey(), second.getKey());
        Assertions.assertTrue(second.getChangedComponents().isEmpty());
        Assertions.assertTrue(second.isKeyReused());
        Assertions.assertEquals("cache key unchanged: every component matches",
            second.getChangeReasons().get(0));
    }

    @Test
    public void planStaysBoundedForLargeInputs() {
        StringBuilder huge = new StringBuilder();
        for (int index = 0; index < 5000; index++) {
            huge.append("line ").append(index).append('\n');
        }
        CacheKeyPlan plan = CacheKeyPlan.derive(null, huge.toString(), huge.toString(),
            huge.toString(), huge.toString(), huge.toString());

        Assertions.assertEquals(64, plan.getKey().length());
        Assertions.assertEquals(CacheKeyPlan.COMPONENT_COUNT,
            plan.getComponentHashes().size());
        Assertions.assertTrue(plan.getChangeReasons().size() <= 1);
        for (String hash : plan.getComponentHashes().values()) {
            Assertions.assertEquals(64, hash.length());
        }
    }
}
