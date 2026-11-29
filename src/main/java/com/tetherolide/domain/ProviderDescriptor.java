package com.tetherolide.domain;

/** A service or inference backend, independent of any account or model. */
public class ProviderDescriptor {

    private String id;
    private String displayName;
    private String protocol;
    private String baseUrl;
    private String authType;
    private String modelsPath;
    private String metadataJson;
    private boolean builtIn;

    public ProviderDescriptor() {
        this.id = "";
        this.displayName = "";
        this.protocol = "openai-compatible";
        this.baseUrl = "";
        this.authType = "api-key";
        this.modelsPath = "/v1/models";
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

    public String getProtocol() {
        return protocol;
    }

    public void setProtocol(String value) {
        this.protocol = value;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String value) {
        this.baseUrl = value;
    }

    public String getAuthType() {
        return authType;
    }

    public void setAuthType(String value) {
        this.authType = value;
    }

    public String getModelsPath() {
        return modelsPath;
    }

    public void setModelsPath(String value) {
        this.modelsPath = value;
    }

    public String getMetadataJson() {
        return metadataJson;
    }

    public void setMetadataJson(String value) {
        this.metadataJson = value;
    }

    public boolean isBuiltIn() {
        return builtIn;
    }

    public void setBuiltIn(boolean value) {
        this.builtIn = value;
    }
}
