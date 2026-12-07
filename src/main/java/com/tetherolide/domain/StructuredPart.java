package com.tetherolide.domain;

/**
 * A structured-output part: a bounded JSON payload plus the id of the schema that
 * describes it.
 *
 * <p>It persists in the existing {@code message_parts} model without a migration:
 * the part type column carries {@link MessagePart#STRUCTURED}, the payload lives in
 * the text slot, and the schema id uses the language slot. Provider-specific raw
 * payloads stay in {@link MessagePart#getProviderJson()} and are interpreted through
 * {@link MessagePart#getMetadataSchemaVersion()}.</p>
 */
public final class StructuredPart extends MessagePart {

    /** Largest JSON payload kept for one structured part. */
    public static final int MAX_JSON_CHARS = 200000;
    /** Largest schema identifier kept for one structured part. */
    public static final int MAX_SCHEMA_ID_CHARS = 256;
    /** Largest provider payload preserved for one part. */
    public static final int MAX_PROVIDER_CHARS = 65536;

    private static final String TRUNCATION_MARKER = "...[truncated]";

    private boolean truncated;

    public StructuredPart() {
        super(STRUCTURED, "");
        this.truncated = false;
    }

    public StructuredPart(String schemaIdValue, String jsonValue) {
        this();
        setSchemaId(schemaIdValue);
        setJson(jsonValue);
    }

    /** Schema identifier, stored in the language slot of the part row. */
    public String getSchemaId() {
        return getLanguage();
    }

    public void setSchemaId(String value) {
        setLanguage(truncate(value, MAX_SCHEMA_ID_CHARS));
    }

    public String getJson() {
        return getText();
    }

    /** Stores a bounded payload; oversized input is cut and flagged. */
    public void setJson(String value) {
        String safe = value == null ? "" : value;
        this.truncated = safe.length() > MAX_JSON_CHARS;
        setText(truncate(safe, MAX_JSON_CHARS));
    }

    /** True when the last payload was cut to the ceiling. */
    public boolean isTruncated() {
        return truncated;
    }

    /** Preserves the raw provider payload with the version of its shape. */
    public void preserveProviderPayload(String json, int schemaVersion) {
        setProviderJson(truncate(json, MAX_PROVIDER_CHARS));
        setMetadataSchemaVersion(schemaVersion);
    }

    /** Rebuilds a structured view from a stored part; never returns null. */
    public static StructuredPart fromMessagePart(MessagePart part) {
        StructuredPart structured = new StructuredPart();
        if (part == null) {
            return structured;
        }
        structured.setIndex(part.getIndex());
        structured.setSchemaId(part.getLanguage());
        structured.setJson(part.getText());
        structured.setMediaType(part.getMediaType());
        structured.setFileName(part.getFileName());
        structured.setAttachmentId(part.getAttachmentId());
        structured.setByteSize(part.getByteSize());
        structured.setProviderJson(part.getProviderJson());
        structured.setMetadataSchemaVersion(part.getMetadataSchemaVersion());
        return structured;
    }

    private static String truncate(String value, int max) {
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
