package com.tetherolide.provider;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** One message in an inference request. */
public class RequestMessage {

    /** Largest inline media payload accepted for a single part. */
    public static final int MAX_PART_BYTES = 4 * 1024 * 1024;
    /** Largest inline media payload accepted across one request. */
    public static final int MAX_REQUEST_BYTES = 8 * 1024 * 1024;

    /** Protocol support mask bits used by {@link #planMedia}. */
    public static final int MEDIA_IMAGE = 1;
    public static final int MEDIA_AUDIO = 2;
    public static final int MEDIA_VIDEO = 4;
    public static final int MEDIA_DOCUMENT = 8;
    public static final int MEDIA_CODE = 16;
    public static final int MEDIA_ALL = MEDIA_IMAGE | MEDIA_AUDIO | MEDIA_VIDEO
            | MEDIA_DOCUMENT | MEDIA_CODE;

    private String role;
    private String content;
    private final List<ToolCall> toolCalls = new ArrayList<ToolCall>();
    private final List<MediaPart> mediaParts = new ArrayList<MediaPart>();
    private String toolCallId = "";
    private String toolName = "";
    private boolean toolError;

    public RequestMessage() {
        this.role = "user";
        this.content = "";
    }

    public RequestMessage(String roleValue, String contentValue) {
        this.role = roleValue;
        this.content = contentValue;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String value) {
        this.role = value;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String value) {
        this.content = value;
    }

    public List<ToolCall> getToolCalls() {
        return toolCalls;
    }

    public List<MediaPart> getMediaParts() {
        return mediaParts;
    }

    /**
     * Adds a media part when it fits the per-part and per-message budget.
     *
     * @return an empty string when added, otherwise a clear note explaining why not
     */
    public String addMediaPart(MediaPart part) {
        if (part == null) {
            return "skipped media part: missing";
        }
        if (!part.hasData() && !part.hasReference()) {
            return skippedNote(part, "no inline data or reference");
        }
        if (part.inlineSize() > MAX_PART_BYTES) {
            return skippedNote(part, "larger than " + MAX_PART_BYTES + " bytes");
        }
        if (mediaBytes() + part.inlineSize() > MAX_REQUEST_BYTES) {
            return skippedNote(part, "request media budget exceeded");
        }
        mediaParts.add(part);
        return "";
    }

    /** Total inline media bytes carried by this message. */
    public long mediaBytes() {
        long total = 0L;
        for (int index = 0; index < mediaParts.size(); index++) {
            total += mediaParts.get(index).inlineSize();
        }
        return total;
    }

    public boolean hasMediaParts() {
        return mediaParts.size() > 0;
    }

    /** One-line note recorded when a part cannot be sent. */
    public static String skippedNote(MediaPart part, String reason) {
        String label = part == null ? "media part" : part.describe();
        return "skipped " + label + ": " + reason;
    }

    /**
     * Selects the parts a protocol can send, charging the shared request budget.
     * Rejected parts append a note instead of disappearing silently.
     */
    public static List<MediaPart> planMedia(List<MediaPart> parts, int supportedMask,
            String protocol, MediaBudget budget, List<String> notes) {
        ArrayList<MediaPart> accepted = new ArrayList<MediaPart>();
        if (parts == null) {
            return accepted;
        }
        for (int index = 0; index < parts.size(); index++) {
            MediaPart part = parts.get(index);
            if ((supportedMask & bitFor(part.getKind())) == 0) {
                notes.add(skippedNote(part,
                        protocol + " has no " + part.getKind() + " representation"));
                continue;
            }
            if (!budget.allows(part)) {
                notes.add(skippedNote(part, "request media budget exceeded"));
                continue;
            }
            if (!part.hasData() && !part.hasReference()) {
                notes.add(skippedNote(part, "no inline data or reference"));
                continue;
            }
            accepted.add(part);
            budget.charge(part);
        }
        return accepted;
    }

    /** Bit for a part kind, or zero when the kind is unknown. */
    public static int bitFor(String kind) {
        if (MediaPart.IMAGE.equals(kind)) {
            return MEDIA_IMAGE;
        }
        if (MediaPart.AUDIO.equals(kind)) {
            return MEDIA_AUDIO;
        }
        if (MediaPart.VIDEO.equals(kind)) {
            return MEDIA_VIDEO;
        }
        if (MediaPart.DOCUMENT.equals(kind)) {
            return MEDIA_DOCUMENT;
        }
        if (MediaPart.CODE.equals(kind)) {
            return MEDIA_CODE;
        }
        return 0;
    }

    /** Appends collected media notes to the streamed finish reason. */
    public static String withMediaNotes(String finishReason, List<String> notes) {
        if (notes == null || notes.size() == 0) {
            return finishReason == null ? "" : finishReason;
        }
        StringBuilder result = new StringBuilder(finishReason == null ? "" : finishReason);
        result.append(" [media: ");
        for (int index = 0; index < notes.size(); index++) {
            if (index > 0) {
                result.append("; ");
            }
            result.append(notes.get(index));
        }
        result.append(']');
        return result.toString();
    }

    /** Short audio format token understood by OpenAI-compatible endpoints. */
    public static String audioFormat(String mediaType) {
        String value = mediaType == null ? "" : mediaType.trim().toLowerCase();
        int slash = value.indexOf('/');
        String format = slash >= 0 ? value.substring(slash + 1) : value;
        if ("mpeg".equals(format) || "mp3".equals(format)) {
            return "mp3";
        }
        if ("x-wav".equals(format) || "wave".equals(format)) {
            return "wav";
        }
        return format.length() == 0 ? "wav" : format;
    }

    public String getToolCallId() {
        return toolCallId;
    }

    public void setToolCallId(String value) {
        this.toolCallId = value == null ? "" : value;
    }

    public String getToolName() {
        return toolName;
    }

    public void setToolName(String value) {
        this.toolName = value == null ? "" : value;
    }

    public boolean isToolError() {
        return toolError;
    }

    public void setToolError(boolean value) {
        this.toolError = value;
    }

    /** One typed media part: kind, MIME type, name and inline bytes or a reference. */
    public static final class MediaPart {

        public static final String IMAGE = "image";
        public static final String AUDIO = "audio";
        public static final String VIDEO = "video";
        public static final String DOCUMENT = "document";
        public static final String CODE = "code";

        private String kind;
        private String mediaType;
        private String name;
        private byte[] data;
        private String reference;

        public MediaPart() {
            this.kind = IMAGE;
            this.mediaType = "";
            this.name = "";
            this.data = null;
            this.reference = "";
        }

        public MediaPart(String kindValue, String mediaTypeValue, String nameValue) {
            this();
            this.kind = kindValue == null ? IMAGE : kindValue;
            this.mediaType = mediaTypeValue == null ? "" : mediaTypeValue;
            this.name = nameValue == null ? "" : nameValue;
        }

        public String getKind() {
            return kind;
        }

        public void setKind(String value) {
            this.kind = value == null ? IMAGE : value;
        }

        public String getMediaType() {
            return mediaType;
        }

        public void setMediaType(String value) {
            this.mediaType = value == null ? "" : value;
        }

        public String getName() {
            return name;
        }

        public void setName(String value) {
            this.name = value == null ? "" : value;
        }

        public byte[] getData() {
            return data;
        }

        /** Stores a private copy; rejects anything beyond the per-part ceiling. */
        public void setData(byte[] value) {
            if (value == null) {
                this.data = null;
                return;
            }
            if (value.length > MAX_PART_BYTES) {
                throw new IllegalArgumentException(
                        "Media part exceeds " + MAX_PART_BYTES + " bytes");
            }
            byte[] copy = new byte[value.length];
            System.arraycopy(value, 0, copy, 0, value.length);
            this.data = copy;
        }

        public String getReference() {
            return reference;
        }

        public void setReference(String value) {
            this.reference = value == null ? "" : value;
        }

        public boolean hasData() {
            return data != null && data.length > 0;
        }

        public boolean hasReference() {
            return reference != null && reference.length() > 0;
        }

        public int inlineSize() {
            return data == null ? 0 : data.length;
        }

        /** MIME type, falling back to a per-kind default when absent. */
        public String effectiveMediaType() {
            if (mediaType != null && mediaType.length() > 0) {
                return mediaType;
            }
            if (AUDIO.equals(kind)) {
                return "audio/wav";
            }
            if (VIDEO.equals(kind)) {
                return "video/mp4";
            }
            if (DOCUMENT.equals(kind)) {
                return "application/pdf";
            }
            if (CODE.equals(kind)) {
                return "text/plain";
            }
            return "image/png";
        }

        public String base64() {
            if (!hasData()) {
                return "";
            }
            return Base64.getEncoder().encodeToString(data);
        }

        public String dataUrl() {
            if (!hasData()) {
                return "";
            }
            return "data:" + effectiveMediaType() + ";base64," + base64();
        }

        /** Decoded text for a code part; empty for other kinds. */
        public String asText() {
            if (!CODE.equals(kind)) {
                return "";
            }
            if (!hasData()) {
                return reference;
            }
            return new String(data, StandardCharsets.UTF_8);
        }

        public String displayName() {
            return name != null && name.length() > 0 ? name : kind;
        }

        /** True when the reference is a fetchable URL rather than a local id. */
        public boolean isUrlReference() {
            return reference != null && (reference.startsWith("http://")
                    || reference.startsWith("https://"));
        }

        /** Readable label used in notes. */
        public String describe() {
            StringBuilder result = new StringBuilder();
            result.append(kind).append(" \"").append(displayName()).append('"');
            if (mediaType != null && mediaType.length() > 0) {
                result.append(" (").append(mediaType).append(')');
            }
            return result.toString();
        }
    }

    /** Tracks the inline media bytes already planned for one request. */
    public static final class MediaBudget {

        private final int limit;
        private int used;

        public MediaBudget() {
            this(MAX_REQUEST_BYTES);
        }

        public MediaBudget(int limitBytes) {
            this.limit = limitBytes > 0 ? limitBytes : MAX_REQUEST_BYTES;
        }

        public int remaining() {
            return limit - used;
        }

        public int used() {
            return used;
        }

        public boolean allows(MediaPart part) {
            return part != null && used + part.inlineSize() <= limit;
        }

        public void charge(MediaPart part) {
            if (part != null) {
                used += part.inlineSize();
            }
        }
    }
}
