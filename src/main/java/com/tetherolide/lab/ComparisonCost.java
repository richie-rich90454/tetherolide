package com.tetherolide.lab;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.TokenUsage;
import java.util.Locale;

/**
 * Estimates the price of one side from the model's declared per-million prices.
 * When a price is missing or not a number the estimate is explicitly unknown;
 * a price is never guessed.
 */
public final class ComparisonCost {

    public static final String UNKNOWN_LABEL = "pricing unknown";

    private ComparisonCost() {
    }

    public static CostEstimate estimate(ModelDescriptor model, TokenUsage usage) {
        if (model == null || usage == null) {
            return CostEstimate.unknown();
        }
        double inputPrice = parsePrice(model.getInputPricePerMillion());
        double outputPrice = parsePrice(model.getOutputPricePerMillion());
        if (Double.isNaN(inputPrice) || Double.isNaN(outputPrice)) {
            return CostEstimate.unknown();
        }
        double amount = usage.getPromptTokens() / 1000000.0 * inputPrice
            + usage.getCompletionTokens() / 1000000.0 * outputPrice;
        String currency = model.getPricingCurrency() == null
            ? "" : model.getPricingCurrency().trim();
        return new CostEstimate(true, amount, currency);
    }

    private static double parsePrice(String raw) {
        if (raw == null) {
            return Double.NaN;
        }
        String text = raw.trim();
        if (text.length() == 0) {
            return Double.NaN;
        }
        try {
            double value = Double.parseDouble(text);
            if (value < 0.0 || Double.isNaN(value) || Double.isInfinite(value)) {
                return Double.NaN;
            }
            return value;
        } catch (NumberFormatException error) {
            return Double.NaN;
        }
    }

    /** A known amount with its currency, or an explicit unknown marker. */
    public static final class CostEstimate {

        private final boolean known;
        private final double amount;
        private final String currency;

        CostEstimate(boolean knownValue, double amountValue, String currencyValue) {
            this.known = knownValue;
            this.amount = amountValue;
            this.currency = currencyValue == null ? "" : currencyValue;
        }

        static CostEstimate unknown() {
            return new CostEstimate(false, 0.0, "");
        }

        public boolean isKnown() {
            return this.known;
        }

        public double getAmount() {
            return this.amount;
        }

        public String getCurrency() {
            return this.currency;
        }

        public String getLabel() {
            if (!this.known) {
                return UNKNOWN_LABEL;
            }
            String number = String.format(Locale.ROOT, "%.6f", Double.valueOf(this.amount));
            return this.currency.length() == 0 ? number : number + " " + this.currency;
        }
    }
}
