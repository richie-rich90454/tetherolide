package com.tetherolide.lab;

import com.tetherolide.domain.TokenUsage;

/** Output, usage, latency and errors measured for one side of a comparison. */
public class SideResult {

    private String output;
    private TokenUsage usage;
    private long latencyMillis;
    private String error;
    private boolean completed;
    private boolean cancelled;
    private String modelId;
    private String providerId;
    private String finishReason;

    public SideResult() {
        this.output = "";
        this.error = "";
        this.modelId = "";
        this.providerId = "";
        this.finishReason = "";
    }

    public String getOutput() {
        return this.output;
    }

    public void setOutput(String value) {
        this.output = value == null ? "" : value;
    }

    public TokenUsage getUsage() {
        return this.usage;
    }

    public void setUsage(TokenUsage value) {
        this.usage = value;
    }

    public long getLatencyMillis() {
        return this.latencyMillis;
    }

    public void setLatencyMillis(long value) {
        this.latencyMillis = value;
    }

    public String getError() {
        return this.error;
    }

    public void setError(String value) {
        this.error = value == null ? "" : value;
    }

    public boolean isCompleted() {
        return this.completed;
    }

    public void setCompleted(boolean value) {
        this.completed = value;
    }

    public boolean isCancelled() {
        return this.cancelled;
    }

    public void setCancelled(boolean value) {
        this.cancelled = value;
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

    public String getFinishReason() {
        return this.finishReason;
    }

    public void setFinishReason(String value) {
        this.finishReason = value == null ? "" : value;
    }
}
