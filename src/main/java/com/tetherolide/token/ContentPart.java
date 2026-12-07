package com.tetherolide.token;

/**
 * One part of a multimodal request. Text parts are counted by the active adapter;
 * every non-text part carries a size hint so accounting never silently returns zero.
 */
public class ContentPart {

    public static final String TEXT = "text";
    public static final String IMAGE = "image";
    public static final String AUDIO = "audio";
    public static final String FILE = "file";

    private final String type;
    private final String text;
    private final long units;
    private final long estimatedTokens;

    public ContentPart(String typeValue, String textValue, long unitValue,
                       long estimatedTokenValue) {
        this.type = typeValue == null || typeValue.length() == 0 ? TEXT : typeValue;
        this.text = textValue == null ? "" : textValue;
        this.units = unitValue;
        this.estimatedTokens = estimatedTokenValue;
    }

    public static ContentPart text(String value) {
        return new ContentPart(TEXT, value, 0L, -1L);
    }

    public static ContentPart image(long estimatedTokens) {
        return new ContentPart(IMAGE, "", 1L, estimatedTokens);
    }

    public static ContentPart audio(long seconds) {
        return new ContentPart(AUDIO, "", seconds, -1L);
    }

    public static ContentPart file(long bytes) {
        return new ContentPart(FILE, "", bytes, -1L);
    }

    public String getType() {
        return type;
    }

    public String getText() {
        return text;
    }

    /** Seconds for audio, bytes for files, 1 for an image. */
    public long getUnits() {
        return units;
    }

    /** A caller-supplied estimate, or -1 when only the default modality estimate applies. */
    public long getEstimatedTokens() {
        return estimatedTokens;
    }

    public boolean isText() {
        return TEXT.equals(type);
    }
}
