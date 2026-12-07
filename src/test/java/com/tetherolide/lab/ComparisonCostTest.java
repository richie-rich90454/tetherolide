package com.tetherolide.lab;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.TokenUsage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies cost estimates use declared prices and never invent a missing one. */
public final class ComparisonCostTest {

    @Test
    public void knownPricingComputesInputAndOutputCost() {
        ModelDescriptor model = new ModelDescriptor();
        model.setInputPricePerMillion("1.0");
        model.setOutputPricePerMillion("2.0");
        model.setPricingCurrency("USD");
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(1000000L);
        usage.setCompletionTokens(500000L);

        ComparisonCost.CostEstimate estimate = ComparisonCost.estimate(model, usage);

        Assertions.assertTrue(estimate.isKnown());
        Assertions.assertEquals(2.0, estimate.getAmount(), 0.0000001);
        Assertions.assertEquals("USD", estimate.getCurrency());
        Assertions.assertEquals("2.000000 USD", estimate.getLabel());
    }

    @Test
    public void zeroTokensIsAKnownZeroCost() {
        ModelDescriptor model = new ModelDescriptor();
        model.setInputPricePerMillion("3");
        model.setOutputPricePerMillion("4");
        ComparisonCost.CostEstimate estimate =
            ComparisonCost.estimate(model, new TokenUsage());
        Assertions.assertTrue(estimate.isKnown());
        Assertions.assertEquals(0.0, estimate.getAmount(), 0.0000001);
    }

    @Test
    public void missingPricesAreUnknown() {
        ModelDescriptor model = new ModelDescriptor();
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(10L);
        ComparisonCost.CostEstimate estimate = ComparisonCost.estimate(model, usage);
        Assertions.assertFalse(estimate.isKnown());
        Assertions.assertEquals(ComparisonCost.UNKNOWN_LABEL, estimate.getLabel());
        Assertions.assertEquals("pricing unknown", estimate.getLabel());
    }

    @Test
    public void onlyOnePriceIsUnknown() {
        ModelDescriptor model = new ModelDescriptor();
        model.setInputPricePerMillion("1.5");
        ComparisonCost.CostEstimate estimate =
            ComparisonCost.estimate(model, new TokenUsage());
        Assertions.assertFalse(estimate.isKnown());
    }

    @Test
    public void nonNumericPriceIsUnknown() {
        ModelDescriptor model = new ModelDescriptor();
        model.setInputPricePerMillion("free");
        model.setOutputPricePerMillion("2");
        ComparisonCost.CostEstimate estimate =
            ComparisonCost.estimate(model, new TokenUsage());
        Assertions.assertFalse(estimate.isKnown());
        Assertions.assertEquals(ComparisonCost.UNKNOWN_LABEL, estimate.getLabel());
    }

    @Test
    public void negativePriceIsUnknown() {
        ModelDescriptor model = new ModelDescriptor();
        model.setInputPricePerMillion("-1");
        model.setOutputPricePerMillion("2");
        Assertions.assertFalse(ComparisonCost.estimate(model, new TokenUsage()).isKnown());
    }

    @Test
    public void missingUsageIsUnknown() {
        ModelDescriptor model = new ModelDescriptor();
        model.setInputPricePerMillion("1");
        model.setOutputPricePerMillion("2");
        Assertions.assertFalse(ComparisonCost.estimate(model, null).isKnown());
        Assertions.assertFalse(ComparisonCost.estimate(null, new TokenUsage()).isKnown());
    }
}
