package com.tetherolide.domain;

import java.util.UUID;

/** A named project rooted at one directory on disk. */
public class Project {

    private UUID id;
    private String name;
    private String rootPath;
    private String description;
    private String metadataJson;
    private long createdAt;
    private long updatedAt;

    public Project() {
        this.id = Ids.newId();
        this.name = "New project";
        this.rootPath = "";
        this.description = "";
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

    public String getName() {
        return name;
    }

    public void setName(String value) {
        this.name = value;
    }

    public String getRootPath() {
        return rootPath;
    }

    public void setRootPath(String value) {
        this.rootPath = value;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String value) {
        this.description = value;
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

    @Override
    public String toString() {
        return this.name == null ? "" : this.name;
    }
}
