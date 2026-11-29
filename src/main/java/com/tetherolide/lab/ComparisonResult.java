package com.tetherolide.lab;

/** The two measured side results produced by one comparison run. */
public class ComparisonResult {

    private SideResult first;
    private SideResult second;
    private String prompt;
    private long createdAt;

    public ComparisonResult() {
        this.first = new SideResult();
        this.second = new SideResult();
        this.prompt = "";
    }

    public SideResult getFirst() {
        return this.first;
    }

    public void setFirst(SideResult value) {
        this.first = value == null ? new SideResult() : value;
    }

    public SideResult getSecond() {
        return this.second;
    }

    public void setSecond(SideResult value) {
        this.second = value == null ? new SideResult() : value;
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
