package com.tetherolide.provider;

import com.tetherolide.domain.ProviderAccount;
import java.util.ArrayList;
import java.util.List;

/** Provider-independent inference request. */
public class InferenceRequest {

    private ProviderAccount account;
    private String modelId;
    private String baseUrl;
    private final List<RequestMessage> messages = new ArrayList<RequestMessage>();
    private String systemInstruction;
    private String toolsJson;
    private double temperature;
    private int maxTokens;
    private boolean streaming;
    private boolean cachePrefix;

    public ProviderAccount getAccount() {
        return account;
    }

    public void setAccount(ProviderAccount value) {
        this.account = value;
    }

    public String getModelId() {
        return modelId;
    }

    public void setModelId(String value) {
        this.modelId = value;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String value) {
        this.baseUrl = value;
    }

    public List<RequestMessage> getMessages() {
        return messages;
    }

    public String getSystemInstruction() {
        return systemInstruction;
    }

    public void setSystemInstruction(String value) {
        this.systemInstruction = value;
    }

    public String getToolsJson() {
        return toolsJson;
    }

    public void setToolsJson(String value) {
        this.toolsJson = value;
    }

    public double getTemperature() {
        return temperature;
    }

    public void setTemperature(double value) {
        this.temperature = value;
    }

    public int getMaxTokens() {
        return maxTokens;
    }

    public void setMaxTokens(int value) {
        this.maxTokens = value;
    }

    public boolean isStreaming() {
        return streaming;
    }

    public void setStreaming(boolean value) {
        this.streaming = value;
    }

    public boolean isCachePrefix() {
        return cachePrefix;
    }

    public void setCachePrefix(boolean value) {
        this.cachePrefix = value;
    }
}
