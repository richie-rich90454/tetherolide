package com.tetherolide.domain;

/** Capabilities reported by discovery or explicitly confirmed by the user. */
public class ModelCapabilities {

    private boolean streaming;
    private boolean streamingKnown;
    private boolean tools;
    private boolean toolsKnown;
    private boolean structuredOutput;
    private boolean structuredOutputKnown;
    private boolean reasoning;
    private boolean reasoningKnown;
    private boolean vision;
    private boolean visionKnown;
    private boolean promptCaching;
    private boolean promptCachingKnown;
    private String unknownFieldsJson;

    public ModelCapabilities() {
        this.unknownFieldsJson = "{}";
    }

    public boolean isStreaming() {
        return streaming;
    }

    public void setStreaming(boolean value) {
        this.streaming = value;
        this.streamingKnown = true;
    }

    public boolean isStreamingKnown() {
        return streamingKnown;
    }

    public void setStreamingKnown(boolean value) {
        this.streamingKnown = value;
    }

    public boolean isTools() {
        return tools;
    }

    public void setTools(boolean value) {
        this.tools = value;
        this.toolsKnown = true;
    }

    public boolean isToolsKnown() {
        return toolsKnown;
    }

    public void setToolsKnown(boolean value) {
        this.toolsKnown = value;
    }

    public boolean isStructuredOutput() {
        return structuredOutput;
    }

    public void setStructuredOutput(boolean value) {
        this.structuredOutput = value;
        this.structuredOutputKnown = true;
    }

    public boolean isStructuredOutputKnown() {
        return structuredOutputKnown;
    }

    public void setStructuredOutputKnown(boolean value) {
        this.structuredOutputKnown = value;
    }

    public boolean isReasoning() {
        return reasoning;
    }

    public void setReasoning(boolean value) {
        this.reasoning = value;
        this.reasoningKnown = true;
    }

    public boolean isReasoningKnown() {
        return reasoningKnown;
    }

    public void setReasoningKnown(boolean value) {
        this.reasoningKnown = value;
    }

    public boolean isVision() {
        return vision;
    }

    public void setVision(boolean value) {
        this.vision = value;
        this.visionKnown = true;
    }

    public boolean isVisionKnown() {
        return visionKnown;
    }

    public void setVisionKnown(boolean value) {
        this.visionKnown = value;
    }

    public boolean isPromptCaching() {
        return promptCaching;
    }

    public void setPromptCaching(boolean value) {
        this.promptCaching = value;
        this.promptCachingKnown = true;
    }

    public boolean isPromptCachingKnown() {
        return promptCachingKnown;
    }

    public void setPromptCachingKnown(boolean value) {
        this.promptCachingKnown = value;
    }

    public String getUnknownFieldsJson() {
        return unknownFieldsJson;
    }

    public void setUnknownFieldsJson(String value) {
        this.unknownFieldsJson = value;
    }
}
