package com.tetherolide.domain;

/** A dynamically discovered model identifier; never a hardcoded enum. */
public class ModelDescriptor {

    private String id;
    private String displayName;
    private String providerId;
    private String accountId;
    private long contextWindow;
    private ModelCapabilities capabilities;
    private String metadataJson;

    public ModelDescriptor() {
        this.id = "";
        this.displayName = "";
        this.providerId = "";
        this.accountId = "";
        this.capabilities = new ModelCapabilities();
        this.metadataJson = "{}";
    }

    public String getId() {
        return id;
    }

    public void setId(String value) {
        this.id = value;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String value) {
        this.displayName = value;
    }

    public String getProviderId() {
        return providerId;
    }

    public void setProviderId(String value) {
        this.providerId = value;
    }

    public String getAccountId() {
        return accountId;
    }

    public void setAccountId(String value) {
        this.accountId = value;
    }

    public long getContextWindow() {
        return contextWindow;
    }

    public void setContextWindow(long value) {
        this.contextWindow = value;
    }

    public ModelCapabilities getCapabilities() {
        return capabilities;
    }

    public void setCapabilities(ModelCapabilities value) {
        this.capabilities = value;
    }

    public String getMetadataJson() {
        return metadataJson;
    }

    public void setMetadataJson(String value) {
        this.metadataJson = value;
    }
}
