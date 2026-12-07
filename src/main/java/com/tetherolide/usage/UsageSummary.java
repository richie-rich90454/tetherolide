package com.tetherolide.usage;

import java.util.List;

/** Aggregated usage: one total plus sorted breakdowns by conversation, model, and provider. */
public final class UsageSummary {

    private final UsageBucket totals;
    private final List<UsageBucket> byModel;
    private final List<UsageBucket> byProvider;
    private final List<UsageBucket> byConversation;

    public UsageSummary(UsageBucket totalsValue, List<UsageBucket> byModelValue,
                        List<UsageBucket> byProviderValue,
                        List<UsageBucket> byConversationValue) {
        this.totals = totalsValue;
        this.byModel = byModelValue;
        this.byProvider = byProviderValue;
        this.byConversation = byConversationValue;
    }

    public UsageBucket getTotals() {
        return totals;
    }

    public List<UsageBucket> getByModel() {
        return byModel;
    }

    public List<UsageBucket> getByProvider() {
        return byProvider;
    }

    public List<UsageBucket> getByConversation() {
        return byConversation;
    }
}
