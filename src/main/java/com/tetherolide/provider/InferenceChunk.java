package com.tetherolide.provider;

import com.tetherolide.domain.TokenUsage;

/** Incremental provider output normalized across protocols. */
public class InferenceChunk {

    public static final String DELTA = "delta";
    public static final String USAGE = "usage";
    public static final String TOOL_CALL = "tool_call";
    public static final String TOOL_RESULT = "tool_result";
    public static final String DONE = "done";
    public static final String ERROR = "error";

    private String type;
    private String text;
    private String toolCallJson;
    private String finishReason;
    private TokenUsage usage;

    public InferenceChunk() {
        this.type = DELTA;
        this.text = "";
        this.toolCallJson = "";
        this.finishReason = "";
    }

    public String getType() {
        return type;
    }

    public void setType(String value) {
        this.type = value;
    }

    public String getText() {
        return text;
    }

    public void setText(String value) {
        this.text = value;
    }

    public String getToolCallJson() {
        return toolCallJson;
    }

    public void setToolCallJson(String value) {
        this.toolCallJson = value;
    }

    public String getFinishReason() {
        return finishReason;
    }

    public void setFinishReason(String value) {
        this.finishReason = value;
    }

    public TokenUsage getUsage() {
        return usage;
    }

    public void setUsage(TokenUsage value) {
        this.usage = value;
    }
}
