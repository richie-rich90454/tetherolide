package com.tetherolide.provider;

import com.tetherolide.domain.TokenUsage;

/** Incremental provider output normalized across protocols. */
public class InferenceChunk {

    public static final String DELTA = "delta";
    public static final String USAGE = "usage";
    public static final String TOOL_CALL = "tool_call";
    public static final String TOOL_RESULT = "tool_result";
    /** One bounded JSON fragment of a structured-output stream. */
    public static final String STRUCTURED_DELTA = "structured_delta";
    public static final String DONE = "done";
    public static final String ERROR = "error";

    /** Largest structured fragment kept on one chunk. */
    public static final int MAX_STRUCTURED_CHARS = 200000;

    private static final String TRUNCATION_MARKER = "...[truncated]";

    private String type;
    private String text;
    private String toolCallJson;
    private String finishReason;
    private TokenUsage usage;
    private String structuredJson;
    private String schemaId;
    private boolean structuredTruncated;

    public InferenceChunk() {
        this.type = DELTA;
        this.text = "";
        this.toolCallJson = "";
        this.finishReason = "";
        this.structuredJson = "";
        this.schemaId = "";
        this.structuredTruncated = false;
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

    /** Bounded JSON fragment of a structured-output stream. */
    public String getStructuredJson() {
        return structuredJson;
    }

    /** Stores a bounded fragment; oversized input is cut and flagged. */
    public void setStructuredJson(String value) {
        String safe = value == null ? "" : value;
        if (safe.length() > MAX_STRUCTURED_CHARS) {
            this.structuredJson = truncate(safe, MAX_STRUCTURED_CHARS);
            this.structuredTruncated = true;
        } else {
            this.structuredJson = safe;
            this.structuredTruncated = false;
        }
    }

    /** Identifier of the schema that describes the accumulated JSON. */
    public String getSchemaId() {
        return schemaId;
    }

    public void setSchemaId(String value) {
        this.schemaId = value == null ? "" : value;
    }

    /** True when the last fragment was cut to the per-chunk ceiling. */
    public boolean isStructuredTruncated() {
        return structuredTruncated;
    }

    static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        if (value.length() <= max) {
            return value;
        }
        int keep = max - TRUNCATION_MARKER.length();
        if (keep < 0) {
            return value.substring(0, max);
        }
        return value.substring(0, keep) + TRUNCATION_MARKER;
    }
}
