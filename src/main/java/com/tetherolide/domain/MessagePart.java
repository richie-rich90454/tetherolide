package com.tetherolide.domain;

/**
 * One typed part of a stored message. Payload fields are bounded by the codec that
 * writes them, so an oversized media payload is rejected before it reaches the database.
 */
public class MessagePart {

    /** Current shape of the provider metadata stored alongside a part. */
    public static final int CURRENT_METADATA_SCHEMA_VERSION = 1;

    public static final String TEXT = "text";
    public static final String MARKDOWN = "markdown";
    public static final String IMAGE = "image";
    public static final String AUDIO = "audio";
    public static final String VIDEO = "video";
    public static final String DOCUMENT = "document";
    public static final String CODE = "code";
    public static final String TOOL_CALL = "tool_call";
    public static final String TOOL_RESULT = "tool_result";
    public static final String STRUCTURED = "structured";
    public static final String PROVIDER = "provider";

    private int index;
    private String type;
    private String text;
    private String mediaType;
    private String fileName;
    private String attachmentId;
    private String language;
    private long byteSize;
    private String providerJson;
    private String payloadJson;
    private int metadataSchemaVersion;

    public MessagePart() {
        this.index = 0;
        this.type = TEXT;
        this.text = "";
        this.mediaType = "";
        this.fileName = "";
        this.attachmentId = "";
        this.language = "";
        this.byteSize = 0L;
        this.providerJson = "";
        this.payloadJson = "";
        this.metadataSchemaVersion = 0;
    }

    public MessagePart(String typeValue, String textValue) {
        this();
        this.type = typeValue;
        this.text = textValue == null ? "" : textValue;
    }

    public int getIndex() {
        return index;
    }

    public void setIndex(int value) {
        this.index = value;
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

    public String getMediaType() {
        return mediaType;
    }

    public void setMediaType(String value) {
        this.mediaType = value;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String value) {
        this.fileName = value;
    }

    public String getAttachmentId() {
        return attachmentId;
    }

    public void setAttachmentId(String value) {
        this.attachmentId = value;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String value) {
        this.language = value;
    }

    public long getByteSize() {
        return byteSize;
    }

    public void setByteSize(long value) {
        this.byteSize = value;
    }

    public String getProviderJson() {
        return providerJson;
    }

    public void setProviderJson(String value) {
        this.providerJson = value;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public void setPayloadJson(String value) {
        this.payloadJson = value;
    }

    /**
     * Version of the provider metadata kept in {@link #getProviderJson()}; 0 means
     * unknown. The value is only ever a non-negative version number.
     */
    public int getMetadataSchemaVersion() {
        return metadataSchemaVersion;
    }

    public void setMetadataSchemaVersion(int value) {
        this.metadataSchemaVersion = value < 0 ? 0 : value;
    }

    public boolean isTextual() {
        return TEXT.equals(type) || MARKDOWN.equals(type) || CODE.equals(type)
            || DOCUMENT.equals(type) || STRUCTURED.equals(type);
    }
}
