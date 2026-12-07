package com.tetherolide.provider;

import com.tetherolide.domain.ProviderAccount;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Provider-independent inference request. */
public class InferenceRequest {

    /** Requested output shape. NONE keeps the provider default (plain text). */
    public enum ResponseFormat {
        NONE,
        JSON_OBJECT,
        JSON_SCHEMA
    }

    /** Upper bound for a requested JSON schema, in characters. */
    public static final int MAX_RESPONSE_SCHEMA_CHARS = 32 * 1024;
    /** Upper bound for the schema name, in characters. */
    public static final int MAX_RESPONSE_SCHEMA_ID_CHARS = 256;

    private ProviderAccount account;
    private String modelId;
    private String baseUrl;
    private final List<RequestMessage> messages = new ArrayList<RequestMessage>();
    private String systemInstruction;
    private String toolsJson;
    private double temperature;
    private int maxTokens;
    private boolean streaming;
    private boolean cachePrefix;
    private ResponseFormat responseFormat = ResponseFormat.NONE;
    private String responseSchemaId = "";
    private String responseSchemaJson = "";

    public ProviderAccount getAccount() {
        return account;
    }

    public void setAccount(ProviderAccount value) {
        this.account = value;
    }

    public String getModelId() {
        return modelId;
    }

    public void setModelId(String value) {
        this.modelId = value;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String value) {
        this.baseUrl = value;
    }

    public List<RequestMessage> getMessages() {
        return messages;
    }

    public String getSystemInstruction() {
        return systemInstruction;
    }

    public void setSystemInstruction(String value) {
        this.systemInstruction = value;
    }

    public String getToolsJson() {
        return toolsJson;
    }

    public void setToolsJson(String value) {
        this.toolsJson = value;
    }

    public double getTemperature() {
        return temperature;
    }

    public void setTemperature(double value) {
        this.temperature = value;
    }

    public int getMaxTokens() {
        return maxTokens;
    }

    public void setMaxTokens(int value) {
        this.maxTokens = value;
    }

    public boolean isStreaming() {
        return streaming;
    }

    public void setStreaming(boolean value) {
        this.streaming = value;
    }

    public boolean isCachePrefix() {
        return cachePrefix;
    }

    public void setCachePrefix(boolean value) {
        this.cachePrefix = value;
    }

    public ResponseFormat getResponseFormat() {
        return responseFormat;
    }

    public void setResponseFormat(ResponseFormat value) {
        this.responseFormat = value == null ? ResponseFormat.NONE : value;
    }

    public String getResponseSchemaId() {
        return responseSchemaId;
    }

    public void setResponseSchemaId(String value) {
        String id = value == null ? "" : value;
        if (id.length() > MAX_RESPONSE_SCHEMA_ID_CHARS) {
            throw new IllegalArgumentException("Response schema id exceeds "
                    + MAX_RESPONSE_SCHEMA_ID_CHARS + " characters");
        }
        this.responseSchemaId = id;
    }

    public String getResponseSchemaJson() {
        return responseSchemaJson;
    }

    /**
     * Stores a bounded JSON schema. The text must be a JSON object; anything
     * else is rejected instead of being forwarded to a provider.
     */
    public void setResponseSchemaJson(String value) {
        String schema = value == null ? "" : value;
        if (schema.length() > MAX_RESPONSE_SCHEMA_CHARS) {
            throw new IllegalArgumentException("Response schema exceeds the "
                    + MAX_RESPONSE_SCHEMA_CHARS + " character bound");
        }
        if (schema.length() > 0) {
            try {
                Json.object(schema);
            } catch (IOException error) {
                throw new IllegalArgumentException("Response schema must be a JSON object",
                        error);
            }
        }
        this.responseSchemaJson = schema;
    }

    /** Sets JSON_SCHEMA with an id and schema in one step. */
    public void requestJsonSchema(String id, String schema) {
        setResponseFormat(ResponseFormat.JSON_SCHEMA);
        setResponseSchemaId(id);
        setResponseSchemaJson(schema);
    }

    /** The schema name sent to providers; a stable default when none was set. */
    public String responseSchemaName() {
        return responseSchemaId.length() > 0 ? responseSchemaId : "response";
    }

    public boolean hasResponseSchema() {
        return responseFormat == ResponseFormat.JSON_SCHEMA
                && responseSchemaJson.length() > 0;
    }

    public boolean hasStructuredOutput() {
        return responseFormat != ResponseFormat.NONE;
    }

    /**
     * Prompt-level JSON instruction for protocols without a native response
     * format. It says plainly that it requests JSON without guaranteeing it.
     */
    public String structuredInstruction() {
        if (responseFormat == ResponseFormat.NONE) {
            return "";
        }
        StringBuilder text = new StringBuilder("Respond with a single JSON ");
        if (!hasResponseSchema()) {
            text.append("object.");
        } else {
            text.append("value that conforms to the JSON schema named ");
            text.append('"').append(responseSchemaName()).append("\": ");
            text.append(responseSchemaJson).append('.');
        }
        text.append(" This is a prompt-level request, not a guaranteed constraint.");
        return text.toString();
    }
}
