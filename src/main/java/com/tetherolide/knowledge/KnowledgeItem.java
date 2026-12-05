package com.tetherolide.knowledge;

import com.tetherolide.domain.Ids;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One stored knowledge document with provenance, text and tags. */
public class KnowledgeItem {

    private UUID id;
    private String title;
    private String sourceType;
    private String sourceId;
    private String text;
    private final List<String> tags = new ArrayList<String>();
    private long createdAt;
    private long updatedAt;
    private boolean favorite;
    private boolean archived;

    public KnowledgeItem() {
        this.id = Ids.newId();
        this.title = "";
        this.sourceType = "text";
        this.sourceId = "";
        this.text = "";
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
    }

    public UUID getId() {
        return this.id;
    }

    public void setId(UUID value) {
        this.id = value;
    }

    public String getTitle() {
        return this.title;
    }

    public void setTitle(String value) {
        this.title = value == null ? "" : value;
    }

    public String getSourceType() {
        return this.sourceType;
    }

    public void setSourceType(String value) {
        this.sourceType = value == null || value.length() == 0 ? "text" : value;
    }

    public String getSourceId() {
        return this.sourceId;
    }

    public void setSourceId(String value) {
        this.sourceId = value == null ? "" : value;
    }

    public String getText() {
        return this.text;
    }

    public void setText(String value) {
        this.text = value == null ? "" : value;
    }

    public List<String> getTags() {
        return this.tags;
    }

    public void setTags(List<String> values) {
        this.tags.clear();
        if (values != null) {
            for (int index = 0; index < values.size(); index++) {
                if (values.get(index) != null) {
                    this.tags.add(values.get(index));
                }
            }
        }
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

    public boolean isFavorite() {
        return this.favorite;
    }

    public void setFavorite(boolean value) {
        this.favorite = value;
    }

    public boolean isArchived() {
        return this.archived;
    }

    public void setArchived(boolean value) {
        this.archived = value;
    }
}
