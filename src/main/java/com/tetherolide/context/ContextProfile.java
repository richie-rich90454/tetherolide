package com.tetherolide.context;

/**
 * Typed context profiles. Each profile fixes how deep retrieval may go and how the
 * remaining budget is shared between retrieved history and the recent window.
 * Values are a named table, not an inference: the same profile always produces
 * the same limits.
 */
public final class ContextProfile {

    /** Conversational use: shallow retrieval, recent turns matter most. */
    public static final ContextProfile CHAT =
        new ContextProfile("chat", -1, 35, 65);

    /** Tool-using agent: balanced retrieval and a larger recent window. */
    public static final ContextProfile AGENT =
        new ContextProfile("agent", 0, 45, 55);

    /** Code review: deepest retrieval, long file snippets are the point. */
    public static final ContextProfile REVIEW =
        new ContextProfile("review", 2, 60, 40);

    private final String name;
    private final int retrievalDepthDelta;
    private final int retrievedWeight;
    private final int historyWeight;

    public ContextProfile(String nameValue, int retrievalDepthDeltaValue,
                          int retrievedWeightValue, int historyWeightValue) {
        this.name = nameValue == null ? "custom" : nameValue;
        this.retrievalDepthDelta = retrievalDepthDeltaValue;
        this.retrievedWeight = retrievedWeightValue < 0 ? 0 : retrievedWeightValue;
        this.historyWeight = historyWeightValue < 0 ? 0 : historyWeightValue;
    }

    public static ContextProfile forName(String name) {
        if (name == null) {
            return CHAT;
        }
        if (AGENT.getName().equalsIgnoreCase(name)) {
            return AGENT;
        }
        if (REVIEW.getName().equalsIgnoreCase(name)) {
            return REVIEW;
        }
        return CHAT;
    }

    public String getName() {
        return name;
    }

    /** Added to the retriever's configured item cap; clamped to at least one item. */
    public int getRetrievalDepthDelta() {
        return retrievalDepthDelta;
    }

    public int getRetrievedWeight() {
        return retrievedWeight;
    }

    public int getHistoryWeight() {
        return historyWeight;
    }
}
