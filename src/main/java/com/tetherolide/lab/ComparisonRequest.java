package com.tetherolide.lab;

/** Two account and model pairs plus the prompt sent to both. */
public class ComparisonRequest {

    private ComparisonSide first;
    private ComparisonSide second;
    private String prompt;

    public ComparisonRequest() {
        this.prompt = "";
    }

    public ComparisonRequest(ComparisonSide firstSide, ComparisonSide secondSide,
                             String promptValue) {
        this.first = firstSide;
        this.second = secondSide;
        this.prompt = promptValue == null ? "" : promptValue;
    }

    public ComparisonSide getFirst() {
        return this.first;
    }

    public void setFirst(ComparisonSide value) {
        this.first = value;
    }

    public ComparisonSide getSecond() {
        return this.second;
    }

    public void setSecond(ComparisonSide value) {
        this.second = value;
    }

    public String getPrompt() {
        return this.prompt;
    }

    public void setPrompt(String value) {
        this.prompt = value == null ? "" : value;
    }
}
