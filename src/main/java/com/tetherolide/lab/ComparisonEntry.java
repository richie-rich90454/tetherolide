package com.tetherolide.lab;

import com.tetherolide.domain.TokenUsage;

/** One measured side of a comparison, flattened so it can be stored on disk. */
public class ComparisonEntry {

    public static final int MAX_OUTPUT_CHARS = 2000;

    private String modelId;
    private String providerId;
    private long latencyMillis;
    private long promptTokens;
    private long completionTokens;
    private long cachedTokens;
    private String finishReason;
    private String output;
    private String error;
    private long timestamp;

    public ComparisonEntry() {
        this.modelId = "";
        this.providerId = "";
        this.finishReason = "";
        this.output = "";
        this.error = "";
    }

    /** Builds a bounded entry from one side of a finished comparison. */
    public static ComparisonEntry fromSide(SideResult side, long createdAt) {
        ComparisonEntry entry = new ComparisonEntry();
        if (side == null) {
            return entry;
        }
        entry.setModelId(side.getModelId());
        entry.setProviderId(side.getProviderId());
        entry.setLatencyMillis(side.getLatencyMillis());
        TokenUsage usage = side.getUsage();
        if (usage != null) {
            entry.setPromptTokens(usage.getPromptTokens());
            entry.setCompletionTokens(usage.getCompletionTokens());
            entry.setCachedTokens(usage.getCachedTokens());
        }
        entry.setFinishReason(side.getFinishReason());
        entry.setOutput(side.getOutput());
        entry.setError(side.getError());
        entry.setTimestamp(createdAt);
        return entry;
    }

    public String getModelId() {
        return this.modelId;
    }

    public void setModelId(String value) {
        this.modelId = value == null ? "" : value;
    }

    public String getProviderId() {
        return this.providerId;
    }

    public void setProviderId(String value) {
        this.providerId = value == null ? "" : value;
    }

    public long getLatencyMillis() {
        return this.latencyMillis;
    }

    public void setLatencyMillis(long value) {
        this.latencyMillis = value;
    }

    public long getPromptTokens() {
        return this.promptTokens;
    }

    public void setPromptTokens(long value) {
        this.promptTokens = value;
    }

    public long getCompletionTokens() {
        return this.completionTokens;
    }

    public void setCompletionTokens(long value) {
        this.completionTokens = value;
    }

    public long getCachedTokens() {
        return this.cachedTokens;
    }

    public void setCachedTokens(long value) {
        this.cachedTokens = value;
    }

    public long getTotalTokens() {
        return this.promptTokens + this.completionTokens;
    }

    public String getFinishReason() {
        return this.finishReason;
    }

    public void setFinishReason(String value) {
        this.finishReason = value == null ? "" : value;
    }

    public String getOutput() {
        return this.output;
    }

    /** Stores at most {@link #MAX_OUTPUT_CHARS} so the history stays bounded. */
    public void setOutput(String value) {
        String text = value == null ? "" : value;
        this.output = text.length() > MAX_OUTPUT_CHARS
            ? text.substring(0, MAX_OUTPUT_CHARS) : text;
    }

    public String getError() {
        return this.error;
    }

    public void setError(String value) {
        this.error = value == null ? "" : value;
    }

    public long getTimestamp() {
        return this.timestamp;
    }

    public void setTimestamp(long value) {
        this.timestamp = value;
    }
}
