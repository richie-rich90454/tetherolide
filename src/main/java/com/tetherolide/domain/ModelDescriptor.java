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
    private String inputModalities;
    private String outputModalities;
    private String tokenizerId;
    private String cacheBehavior;
    private String inputPricePerMillion;
    private String outputPricePerMillion;
    private String pricingCurrency;
    private String availabilityStatus;
    private int metadataSchemaVersion;

    public ModelDescriptor() {
        this.id = "";
        this.displayName = "";
        this.providerId = "";
        this.accountId = "";
        this.capabilities = new ModelCapabilities();
        this.metadataJson = "{}";
        this.inputModalities = "";
        this.outputModalities = "";
        this.tokenizerId = "";
        this.cacheBehavior = "";
        this.inputPricePerMillion = "";
        this.outputPricePerMillion = "";
        this.pricingCurrency = "";
        this.availabilityStatus = "";
        this.metadataSchemaVersion = 0;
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

    /** Comma-separated input modalities, or an empty string when unknown. */
    public String getInputModalities() {
        return inputModalities;
    }

    public void setInputModalities(String value) {
        this.inputModalities = value == null ? "" : value;
    }

    /** Comma-separated output modalities, or an empty string when unknown. */
    public String getOutputModalities() {
        return outputModalities;
    }

    public void setOutputModalities(String value) {
        this.outputModalities = value == null ? "" : value;
    }

    public String getTokenizerId() {
        return tokenizerId;
    }

    public void setTokenizerId(String value) {
        this.tokenizerId = value == null ? "" : value;
    }

    public String getCacheBehavior() {
        return cacheBehavior;
    }

    public void setCacheBehavior(String value) {
        this.cacheBehavior = value == null ? "" : value;
    }

    public String getInputPricePerMillion() {
        return inputPricePerMillion;
    }

    public void setInputPricePerMillion(String value) {
        this.inputPricePerMillion = value == null ? "" : value;
    }

    public String getOutputPricePerMillion() {
        return outputPricePerMillion;
    }

    public void setOutputPricePerMillion(String value) {
        this.outputPricePerMillion = value == null ? "" : value;
    }

    public String getPricingCurrency() {
        return pricingCurrency;
    }

    public void setPricingCurrency(String value) {
        this.pricingCurrency = value == null ? "" : value;
    }

    public String getAvailabilityStatus() {
        return availabilityStatus;
    }

    public void setAvailabilityStatus(String value) {
        this.availabilityStatus = value == null ? "" : value;
    }

    /** Version of the provider metadata this descriptor was read from; 0 means unknown. */
    public int getMetadataSchemaVersion() {
        return metadataSchemaVersion;
    }

    public void setMetadataSchemaVersion(int value) {
        this.metadataSchemaVersion = value;
    }
}
