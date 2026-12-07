package com.tetherolide.ui.chat;

import com.tetherolide.domain.MessagePart;
import java.util.Locale;

/**
 * Pure classification and labeling for non-image message parts (documents, audio,
 * video). Kept separate from ChatView so the rules can be tested without JavaFX.
 */
public final class AttachmentParts {

    public static final int MAX_PREVIEW_CHARS = 2000;

    private AttachmentParts() {
    }

    public static String kindLabel(String type) {
        if (MessagePart.DOCUMENT.equals(type)) {
            return "Document";
        }
        if (MessagePart.AUDIO.equals(type)) {
            return "Audio";
        }
        if (MessagePart.VIDEO.equals(type)) {
            return "Video";
        }
        if (MessagePart.IMAGE.equals(type)) {
            return "Image";
        }
        return "Attachment";
    }

    /** Only plain text and Markdown documents are safe and useful to preview inline. */
    public static boolean isPreviewableDocument(String mediaType) {
        if (mediaType == null) {
            return false;
        }
        String lower = mediaType.toLowerCase(Locale.ROOT).trim();
        return "text/plain".equals(lower) || "text/markdown".equals(lower)
            || "text/x-markdown".equals(lower);
    }

    public static boolean hasPreview(MessagePart part) {
        return part != null && MessagePart.DOCUMENT.equals(part.getType())
            && isPreviewableDocument(part.getMediaType())
            && part.getText() != null && part.getText().length() > 0;
    }

    /** One chip line: kind, name, media type, and size, skipping fields that are absent. */
    public static String chipText(MessagePart part) {
        if (part == null) {
            return "Attachment";
        }
        StringBuilder text = new StringBuilder(kindLabel(part.getType()));
        String name = part.getFileName() == null ? "" : part.getFileName().trim();
        if (name.length() > 0) {
            text.append(" \u00b7 ").append(name);
        }
        String mediaType = part.getMediaType() == null ? "" : part.getMediaType().trim();
        if (mediaType.length() > 0) {
            text.append(" \u00b7 ").append(mediaType);
        }
        if (part.getByteSize() > 0) {
            text.append(" \u00b7 ").append(ChatView.formatBytes(part.getByteSize()));
        }
        return text.toString();
    }

    /** Bounded preview text; the marker tells the reader the document was cut. */
    public static String previewText(String text, int max) {
        if (text == null) {
            return "";
        }
        if (max <= 0 || text.length() <= max) {
            return text;
        }
        String marker = "\n...[preview truncated]";
        int keep = max - marker.length();
        if (keep < 0) {
            return text.substring(0, max);
        }
        return text.substring(0, keep) + marker;
    }
}
