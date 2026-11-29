package com.tetherolide.lab;

import com.tetherolide.domain.Ids;

/** A named reusable prompt managed by the prompt preset store. */
public class PromptPreset {

    private String id;
    private String name;
    private String prompt;
    private long createdAt;

    public PromptPreset() {
        this.id = Ids.newId().toString();
        this.name = "";
        this.prompt = "";
        this.createdAt = System.currentTimeMillis();
    }

    public String getId() {
        return this.id;
    }

    public void setId(String value) {
        this.id = value == null ? "" : value;
    }

    public String getName() {
        return this.name;
    }

    public void setName(String value) {
        this.name = value == null ? "" : value;
    }

    public String getPrompt() {
        return this.prompt;
    }

    public void setPrompt(String value) {
        this.prompt = value == null ? "" : value;
    }

    public long getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(long value) {
        this.createdAt = value;
    }
}
