package com.tetherolide.knowledge;

import com.tetherolide.domain.Ids;
import java.util.UUID;

/** A named group of knowledge items, like a folder or shelf. */
public class KnowledgeCollection {

    private UUID id;
    private String name;
    private long createdAt;
    private long updatedAt;

    public KnowledgeCollection() {
        this.id = Ids.newId();
        this.name = "";
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
    }

    public UUID getId() {
        return this.id;
    }

    public void setId(UUID value) {
        this.id = value;
    }

    public String getName() {
        return this.name;
    }

    public void setName(String value) {
        this.name = value == null ? "" : value;
    }

    public long getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(long value) {
        this.createdAt = value;
    }

    public long getUpdatedAt() {
        return this.updatedAt;
    }

    public void setUpdatedAt(long value) {
        this.updatedAt = value;
    }
}
