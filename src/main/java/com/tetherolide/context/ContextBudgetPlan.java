package com.tetherolide.context;

import com.tetherolide.domain.ModelDescriptor;

/**
 * How one request's token budget is divided. When a model context window is known
 * the plan reserves room for the response and never exceeds the window. When it is
 * unknown the caller's budget is trusted as-is and the plan is marked conservative.
 */
public final class ContextBudgetPlan {

    /** Room kept for the model's own output when the context window is known. */
    public static final long DEFAULT_OUTPUT_RESERVE = 1024L;
    /** A known window also reserves this fraction for output and protocol overhead. */
    public static final int MODEL_RESERVE_DIVISOR = 8;
    /** Share of a request's budget a single tool result may consume after compaction. */
    public static final int TOOL_OUTPUT_SHARE_PERCENT = 25;
    /** Even a tiny budget leaves a tool result this many tokens. */
    public static final int MIN_TOOL_OUTPUT_TOKENS = 64;

    private final int totalBudget;
    private final long retrievedBudget;
    private final long historyBudget;
    private final boolean split;
    private final long modelWindow;
    private final boolean modelWindowKnown;
    private final boolean conservative;
    private final String profileName;
    private final int toolOutputBudget;

    private ContextBudgetPlan(int totalBudgetValue, long retrievedBudgetValue,
                              long historyBudgetValue, boolean splitValue,
                              long modelWindowValue, boolean modelWindowKnownValue,
                              boolean conservativeValue, String profileNameValue,
                              int toolOutputBudgetValue) {
        this.totalBudget = totalBudgetValue;
        this.retrievedBudget = retrievedBudgetValue;
        this.historyBudget = historyBudgetValue;
        this.split = splitValue;
        this.modelWindow = modelWindowValue;
        this.modelWindowKnown = modelWindowKnownValue;
        this.conservative = conservativeValue;
        this.profileName = profileNameValue;
        this.toolOutputBudget = toolOutputBudgetValue;
    }

    /** Original behavior: one shared pool for summary, retrieval and history. */
    public static ContextBudgetPlan legacy(int maxTokens, int prefixTokens) {
        int total = maxTokens < 0 ? 0 : maxTokens;
        long remaining = Math.max(0L, (long) total - prefixTokens);
        return new ContextBudgetPlan(total, remaining, remaining, false, 0L, false,
            true, "legacy", toolBudget(total));
    }

    /** Profile-weighted split of whatever the stable prefix leaves behind. */
    public static ContextBudgetPlan forProfile(int maxTokens, int prefixTokens,
                                               ContextProfile profile,
                                               ModelDescriptor model) {
        ContextProfile active = profile == null ? ContextProfile.CHAT : profile;
        long window = model == null ? 0L : model.getContextWindow();
        boolean windowKnown = window > 0L;
        int total = maxTokens < 0 ? 0 : maxTokens;
        boolean conservative = true;
        if (windowKnown) {
            long reserve = Math.max(DEFAULT_OUTPUT_RESERVE, window / MODEL_RESERVE_DIVISOR);
            long usable = window - reserve;
            if (usable < 1L) {
                usable = 1L;
            }
            if (usable < total) {
                total = (int) usable;
            }
            conservative = false;
        }
        long remaining = Math.max(0L, (long) total - prefixTokens);
        int weightSum = active.getRetrievedWeight() + active.getHistoryWeight();
        long retrieved;
        long history;
        if (weightSum <= 0) {
            retrieved = remaining;
            history = 0L;
        } else {
            retrieved = remaining * active.getRetrievedWeight() / weightSum;
            history = remaining - retrieved;
        }
        return new ContextBudgetPlan(total, retrieved, history, true, window,
            windowKnown, conservative, active.getName(), toolBudget(total));
    }

    private static int toolBudget(int total) {
        int share = total * TOOL_OUTPUT_SHARE_PERCENT / 100;
        return Math.max(MIN_TOOL_OUTPUT_TOKENS, share);
    }

    public int getTotalBudget() {
        return totalBudget;
    }

    public long getRetrievedBudget() {
        return retrievedBudget;
    }

    public long getHistoryBudget() {
        return historyBudget;
    }

    /** True when retrieval and history have separate caps instead of one pool. */
    public boolean isSplit() {
        return split;
    }

    public long getModelWindow() {
        return modelWindow;
    }

    public boolean isModelWindowKnown() {
        return modelWindowKnown;
    }

    /** True when the window was unknown and the caller's budget was trusted. */
    public boolean isConservative() {
        return conservative;
    }

    public String getProfileName() {
        return profileName;
    }

    public int getToolOutputBudget() {
        return toolOutputBudget;
    }
}
