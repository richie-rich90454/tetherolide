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
    /*
     * Runtime state lives beside the account row and is persisted inside
     * metadata_json, so no schema migration is needed. It only ever holds
     * normalized kinds, timestamps and a short note, never credential values.
     */
    private String lastErrorKind;
    private long lastErrorAt;
    private long lastSuccessAt;
    private String quotaNote;
    private String authErrorKind;
    private long authErrorAt;
    private long authRefreshAt;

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
        this.lastErrorKind = "";
        this.lastErrorAt = 0L;
        this.lastSuccessAt = 0L;
        this.quotaNote = "";
        this.authErrorKind = "";
        this.authErrorAt = 0L;
        this.authRefreshAt = 0L;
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

    public String getLastErrorKind() {
        return lastErrorKind == null ? "" : lastErrorKind;
    }

    public void setLastErrorKind(String value) {
        this.lastErrorKind = value == null ? "" : value;
    }

    public long getLastErrorAt() {
        return lastErrorAt;
    }

    public void setLastErrorAt(long value) {
        this.lastErrorAt = value;
    }

    public long getLastSuccessAt() {
        return lastSuccessAt;
    }

    public void setLastSuccessAt(long value) {
        this.lastSuccessAt = value;
    }

    public String getQuotaNote() {
        return quotaNote == null ? "" : quotaNote;
    }

    public void setQuotaNote(String value) {
        this.quotaNote = value == null ? "" : value;
    }

    public String getAuthErrorKind() {
        return authErrorKind == null ? "" : authErrorKind;
    }

    public void setAuthErrorKind(String value) {
        this.authErrorKind = value == null ? "" : value;
    }

    public long getAuthErrorAt() {
        return authErrorAt;
    }

    public void setAuthErrorAt(long value) {
        this.authErrorAt = value;
    }

    public long getAuthRefreshAt() {
        return authRefreshAt;
    }

    public void setAuthRefreshAt(long value) {
        this.authRefreshAt = value;
    }

    /** Clears every recorded runtime value so the account starts fresh. */
    public void clearRuntimeState() {
        this.lastErrorKind = "";
        this.lastErrorAt = 0L;
        this.lastSuccessAt = 0L;
        this.quotaNote = "";
        this.authErrorKind = "";
        this.authErrorAt = 0L;
        this.authRefreshAt = 0L;
    }
}
