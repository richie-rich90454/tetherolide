package com.tetherolide.domain;

import java.util.UUID;

/** Metadata for a content-addressed attachment. */
public class Attachment {

    private UUID id;
    private String sha256;
    private long sizeBytes;
    private String mediaType;
    private String storageKey;
    private String fileName;
    private long createdAt;

    public Attachment() {
        this.id = Ids.newId();
        this.sha256 = "";
        this.mediaType = "application/octet-stream";
        this.storageKey = "";
        this.fileName = "";
        this.createdAt = System.currentTimeMillis();
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID value) {
        this.id = value;
    }

    public String getSha256() {
        return sha256;
    }

    public void setSha256(String value) {
        this.sha256 = value;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(long value) {
        this.sizeBytes = value;
    }

    public String getMediaType() {
        return mediaType;
    }

    public void setMediaType(String value) {
        this.mediaType = value;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public void setStorageKey(String value) {
        this.storageKey = value;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String value) {
        this.fileName = value;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long value) {
        this.createdAt = value;
    }
}
