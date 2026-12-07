package com.tetherolide.usage;

import com.tetherolide.agent.AgentJson;

/**
 * One persisted usage report: a run's folded token counters plus the labels
 * needed to group them by conversation, model, and provider.
 */
public final class UsageRecord {

    public static final String UNKNOWN_MODEL = "Unknown model";
    public static final String UNKNOWN_PROVIDER = "Unknown provider";
    public static final String UNLINKED_CONVERSATION = "Unlinked runs";

    private String runId;
    private String conversationId;
    private String modelId;
    private String providerId;
    private String providerName;
    private long createdAt;
    private long requests;
    private long promptTokens;
    private long completionTokens;
    private long cachedTokens;
    private long cacheCreationTokens;

    private UsageRecord() {
        this.runId = "";
        this.modelId = "";
        this.providerId = "";
        this.providerName = "";
    }

    /**
     * Reads the {@code usage_v1} counters that {@code RunAccounting} folds into
     * run metadata. Missing counters read as zero rather than failing the page.
     */
    public static UsageRecord fromRun(String runIdValue, String modelIdValue,
                                      String providerIdValue, String providerNameValue,
                                      long createdAtValue, String metadataJson) {
        UsageRecord record = new UsageRecord();
        record.runId = runIdValue == null ? "" : runIdValue;
        record.modelId = modelIdValue == null ? "" : modelIdValue;
        record.providerId = providerIdValue == null ? "" : providerIdValue;
        record.providerName = providerNameValue == null ? "" : providerNameValue;
        record.createdAt = createdAtValue;
        String usage = AgentJson.field(metadataJson, "usage_v1");
        record.requests = longValue(usage, "calls");
        record.promptTokens = longValue(usage, "prompt");
        record.completionTokens = longValue(usage, "completion");
        record.cachedTokens = longValue(usage, "cached");
        record.cacheCreationTokens = longValue(usage, "cacheCreation");
        record.conversationId = AgentJson.field(metadataJson, "conversationId");
        if (record.conversationId.length() == 0) {
            record.conversationId = null;
        }
        return record;
    }

    /** Tolerant reader for the flat numeric object stored under usage_v1. */
    private static long longValue(String json, String key) {
        if (json == null || json.length() == 0) {
            return 0L;
        }
        String needle = "\"" + key + "\"";
        int position = json.indexOf(needle);
        if (position < 0) {
            return 0L;
        }
        int colon = json.indexOf(':', position + needle.length());
        if (colon < 0) {
            return 0L;
        }
        int index = colon + 1;
        while (index < json.length() && Character.isWhitespace(json.charAt(index))) {
            index++;
        }
        int start = index;
        while (index < json.length() && Character.isDigit(json.charAt(index))) {
            index++;
        }
        if (start == index) {
            return 0L;
        }
        try {
            return Long.parseLong(json.substring(start, index));
        } catch (NumberFormatException error) {
            return 0L;
        }
    }

    public String getRunId() {
        return runId;
    }

    public String getConversationId() {
        return conversationId;
    }

    public String getModelId() {
        return modelId;
    }

    public String getProviderId() {
        return providerId;
    }

    public String getProviderName() {
        return providerName;
    }

    public String getModelLabel() {
        return modelId.length() == 0 ? UNKNOWN_MODEL : modelId;
    }

    public String getProviderLabel() {
        if (providerName.length() > 0) {
            return providerName;
        }
        return providerId.length() == 0 ? UNKNOWN_PROVIDER : providerId;
    }

    public String getConversationLabel() {
        return conversationId == null ? UNLINKED_CONVERSATION : conversationId;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public long getRequests() {
        return requests;
    }

    public long getPromptTokens() {
        return promptTokens;
    }

    public long getCompletionTokens() {
        return completionTokens;
    }

    public long getCachedTokens() {
        return cachedTokens;
    }

    public long getCacheCreationTokens() {
        return cacheCreationTokens;
    }

    /** Prompt tokens the provider neither served from cache nor wrote to it. */
    public long getUncachedTokens() {
        long uncached = promptTokens - cachedTokens - cacheCreationTokens;
        return uncached > 0 ? uncached : 0L;
    }

    public long getTotalTokens() {
        return promptTokens + completionTokens;
    }

    public boolean hasUsage() {
        return requests > 0;
    }
}
