package com.tetherolide.domain;

/** Capabilities reported by discovery or explicitly confirmed by the user. */
public class ModelCapabilities {

    private boolean streaming;
    private boolean tools;
    private boolean structuredOutput;
    private boolean reasoning;
    private boolean vision;
    private boolean promptCaching;
    private String unknownFieldsJson;

    public ModelCapabilities() {
        this.unknownFieldsJson = "{}";
    }

    public boolean isStreaming() {
        return streaming;
    }

    public void setStreaming(boolean value) {
        this.streaming = value;
    }

    public boolean isTools() {
        return tools;
    }

    public void setTools(boolean value) {
        this.tools = value;
    }

    public boolean isStructuredOutput() {
        return structuredOutput;
    }

    public void setStructuredOutput(boolean value) {
        this.structuredOutput = value;
    }

    public boolean isReasoning() {
        return reasoning;
    }

    public void setReasoning(boolean value) {
        this.reasoning = value;
    }

    public boolean isVision() {
        return vision;
    }

    public void setVision(boolean value) {
        this.vision = value;
    }

    public boolean isPromptCaching() {
        return promptCaching;
    }

    public void setPromptCaching(boolean value) {
        this.promptCaching = value;
    }

    public String getUnknownFieldsJson() {
        return unknownFieldsJson;
    }

    public void setUnknownFieldsJson(String value) {
        this.unknownFieldsJson = value;
    }
}
