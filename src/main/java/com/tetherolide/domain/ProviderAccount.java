package com.tetherolide.domain;

import java.util.UUID;

/** One independent authenticated identity for a provider. */
public class ProviderAccount {

    private UUID id;
    private String providerId;
    private String displayName;
    private String authType;
    private String endpoint;
    private String credentialRef;
    private String metadataJson;
    private long createdAt;
    private long updatedAt;

    public ProviderAccount() {
        this.id = Ids.newId();
        this.providerId = "";
        this.displayName = "";
        this.authType = "api-key";
        this.endpoint = "";
        this.credentialRef = "";
        this.metadataJson = "{}";
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID value) {
        this.id = value;
    }

    public String getProviderId() {
        return providerId;
    }

    public void setProviderId(String value) {
        this.providerId = value;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String value) {
        this.displayName = value;
    }

    public String getAuthType() {
        return authType;
    }

    public void setAuthType(String value) {
        this.authType = value;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String value) {
        this.endpoint = value;
    }

    public String getCredentialRef() {
        return credentialRef;
    }

    public void setCredentialRef(String value) {
        this.credentialRef = value;
    }

    public String getMetadataJson() {
        return metadataJson;
    }

    public void setMetadataJson(String value) {
        this.metadataJson = value;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long value) {
        this.createdAt = value;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long value) {
        this.updatedAt = value;
    }
}
