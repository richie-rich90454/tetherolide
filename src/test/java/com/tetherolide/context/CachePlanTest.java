package com.tetherolide.context;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests prefix signatures, invalidation reasons and cache-read reporting. */
public class CachePlanTest {

    @Test
    public void firstBuildHasNoPreviousPrefix() {
        ContextBuilder builder = new ContextBuilder();
        ContextSnapshot snapshot = builder.build("system", "workspace", "[]", null, 1000);

        CachePlan plan = snapshot.getCachePlan();
        Assertions.assertTrue(plan.hasChanges());
        Assertions.assertTrue(plan.getChangedComponents().contains("system"));
        Assertions.assertTrue(plan.getChangedComponents().contains("tools"));
        Assertions.assertEquals("first snapshot: no previous prefix signature",
            plan.getInvalidationReasons().get(0));
        Assertions.assertEquals(0, plan.getCacheReadTokens());
        Assertions.assertFalse(plan.isPricingKnown());
    }

    @Test
    public void unchangedPrefixIsReused() {
        ContextBuilder builder = new ContextBuilder();
        ContextSnapshot first = builder.build("system", "workspace", "[]", null, 1000);
        ContextSnapshot second = builder.build("system", "workspace", "[]", null, 1000);

        CachePlan plan = second.getCachePlan();
        Assertions.assertFalse(plan.hasChanges());
        Assertions.assertTrue(plan.getChangedComponents().isEmpty());
        Assertions.assertTrue(plan.isPrefixReused());
        Assertions.assertEquals(first.getPrefixTokens(), plan.getCacheReadTokens());
        Assertions.assertEquals(plan.getCacheReadTokens(),
            plan.getEstimatedSavingsTokens());
        Assertions.assertFalse(plan.isPricingKnown());
    }

    @Test
    public void changedComponentInvalidatesThePrefix() {
        ContextBuilder builder = new ContextBuilder();
        ContextRequest request = new ContextRequest();
        request.setMaxContextTokens(1000);
        request.setSystemInstruction("system");
        request.setApplicationInstruction("A");
        builder.build(request);
        request.setApplicationInstruction("B");

        ContextSnapshot second = builder.build(request);

        CachePlan plan = second.getCachePlan();
        Assertions.assertTrue(plan.getChangedComponents().contains("application"));
        Assertions.assertTrue(plan.getInvalidationReasons()
            .contains("component application changed"));
        Assertions.assertEquals(0, plan.getCacheReadTokens());
    }

    @Test
    public void removedComponentIsReported() {
        ContextBuilder builder = new ContextBuilder();
        ContextRequest request = new ContextRequest();
        request.setMaxContextTokens(1000);
        request.setSystemInstruction("system");
        request.setToolsJson("[]");
        builder.build(request);
        request.setToolsJson("");

        ContextSnapshot second = builder.build(request);

        CachePlan plan = second.getCachePlan();
        Assertions.assertTrue(plan.getChangedComponents().contains("tools"));
        Assertions.assertTrue(plan.getInvalidationReasons()
            .contains("component tools removed"));
    }

    @Test
    public void modelWithoutPromptCachingReportsWhy() {
        ModelCapabilities capabilities = new ModelCapabilities();
        capabilities.setPromptCaching(false);
        ModelDescriptor model = new ModelDescriptor();
        model.setCapabilities(capabilities);
        ContextBuilder builder = new ContextBuilder();
        ContextRequest request = new ContextRequest();
        request.setMaxContextTokens(1000);
        request.setSystemInstruction("system");
        request.setModel(model);
        builder.build(request);

        ContextSnapshot second = builder.build(request);

        CachePlan plan = second.getCachePlan();
        Assertions.assertTrue(plan.getInvalidationReasons()
            .contains("model capabilities report no prompt caching"));
        Assertions.assertEquals(0, plan.getCacheReadTokens());
        Assertions.assertFalse(plan.isPrefixReused());
    }
}
