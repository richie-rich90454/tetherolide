package com.tetherolide.conversation.advanced;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.MessagePart;
import com.tetherolide.provider.RequestMessage;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Bounded codec for typed message parts.
 *
 * <p>Textual payloads are truncated to a fixed ceiling and provider metadata is capped,
 * so a malformed or hostile message can never persist an unbounded blob. Media parts
 * reference a content-addressed attachment instead of embedding raw bytes.</p>
 */
public final class MessageParts {

    public static final int MAX_TEXT_CHARS = 200000;
    public static final int MAX_NAME_CHARS = 512;
    public static final int MAX_PROVIDER_CHARS = 65536;

    private static final JsonFactory FACTORY = new JsonFactory();

    private MessageParts() {
    }

    /** Encodes one part as bounded JSON; unknown types are kept as provider payloads. */
    public static String payloadJson(MessagePart part) {
        if (part == null) {
            throw new IllegalArgumentException("Part is required");
        }
        StringWriter output = new StringWriter();
        try {
            JsonGenerator generator = FACTORY.createGenerator(output);
            try {
                generator.writeStartObject();
                generator.writeStringField("type", bounded(part.getType(), MAX_NAME_CHARS));
                generator.writeStringField("text", bounded(part.getText(), MAX_TEXT_CHARS));
                generator.writeStringField("mediaType", bounded(part.getMediaType(), MAX_NAME_CHARS));
                generator.writeStringField("fileName", bounded(part.getFileName(), MAX_NAME_CHARS));
                generator.writeStringField("attachmentId",
                    bounded(part.getAttachmentId(), MAX_NAME_CHARS));
                generator.writeStringField("language", bounded(part.getLanguage(), MAX_NAME_CHARS));
                generator.writeNumberField("byteSize", Math.max(part.getByteSize(), 0L));
                generator.writeStringField("providerJson",
                    bounded(part.getProviderJson(), MAX_PROVIDER_CHARS));
                generator.writeEndObject();
            } finally {
                generator.close();
            }
        } catch (IOException error) {
            throw new IllegalStateException("Could not encode message part", error);
        }
        return output.toString();
    }

    /** Decodes a stored payload, tolerating absent fields from older rows. */
    public static MessagePart decode(int index, String type, String payloadJson) {
        MessagePart part = new MessagePart();
        part.setIndex(index);
        part.setType(type == null || type.length() == 0 ? MessagePart.TEXT : type);
        part.setPayloadJson(payloadJson == null ? "" : payloadJson);
        if (payloadJson == null || payloadJson.length() == 0) {
            return part;
        }
        try {
            Map<String, String> fields = AdvancedJson.object(payloadJson);
            part.setType(firstNonEmpty(fields.get("type"), part.getType()));
            part.setText(value(fields.get("text")));
            part.setMediaType(value(fields.get("mediaType")));
            part.setFileName(value(fields.get("fileName")));
            part.setAttachmentId(value(fields.get("attachmentId")));
            part.setLanguage(value(fields.get("language")));
            part.setByteSize(parseLong(fields.get("byteSize")));
            part.setProviderJson(value(fields.get("providerJson")));
        } catch (IOException error) {
            // A legacy or foreign payload stays opaque instead of failing the whole thread.
            part.setText(payloadJson);
        }
        return part;
    }

    /**
     * Reads typed parts from a message's content JSON.
     *
     * <p>The versioned shape is {@code {"version":1,"parts":[...]}}; a plain
     * {@code {"text":"..."}} message yields a single text part.</p>
     */
    public static List<MessagePart> parseContentJson(String contentJson) {
        ArrayList<MessagePart> parts = new ArrayList<MessagePart>();
        if (contentJson == null || contentJson.trim().length() == 0) {
            return parts;
        }
        try {
            Map<String, String> root = AdvancedJson.object(contentJson);
            String text = value(root.get("text"));
            String partsJson = root.get("parts");
            if (partsJson == null || partsJson.length() == 0) {
                if (text.length() > 0) {
                    MessagePart part = new MessagePart(MessagePart.TEXT, text);
                    parts.add(part);
                }
                return parts;
            }
            List<String> encoded = AdvancedJson.elements(partsJson);
            for (int index = 0; index < encoded.size(); index++) {
                Map<String, String> fields = AdvancedJson.object(encoded.get(index));
                String type = firstNonEmpty(fields.get("type"), MessagePart.TEXT);
                MessagePart part = new MessagePart(type, value(fields.get("text")));
                part.setIndex(index);
                part.setMediaType(value(fields.get("mediaType")));
                part.setFileName(value(fields.get("fileName")));
                part.setAttachmentId(value(fields.get("attachmentId")));
                part.setLanguage(value(fields.get("language")));
                part.setByteSize(parseLong(fields.get("byteSize")));
                parts.add(part);
            }
        } catch (IOException error) {
            MessagePart fallback = new MessagePart(MessagePart.TEXT, contentJson);
            parts.add(fallback);
        }
        return parts;
    }

    /** Non-text parts that a provider adapter may map to native content blocks. */
    public static List<MessagePart> mediaParts(ChatMessage message) {
        ArrayList<MessagePart> media = new ArrayList<MessagePart>();
        List<MessagePart> parts = parseContentJson(message.getContentJson());
        for (int index = 0; index < parts.size(); index++) {
            MessagePart part = parts.get(index);
            if (!part.isTextual() && !MessagePart.TOOL_CALL.equals(part.getType())
                    && !MessagePart.TOOL_RESULT.equals(part.getType())) {
                media.add(part);
            }
        }
        return media;
    }

    /**
     * Adds a readable descriptor for every media part to the request content.
     *
     * <p>{@link RequestMessage} carries a single text field today, so adapters that can
     * send native blocks should read {@link #mediaParts(ChatMessage)} instead of this
     * fallback text.</p>
     */
    public static void applyToRequest(RequestMessage request, ChatMessage message) {
        List<MessagePart> media = mediaParts(message);
        if (media.size() == 0) {
            return;
        }
        StringBuilder content = new StringBuilder(value(request.getContent()));
        for (int index = 0; index < media.size(); index++) {
            if (content.length() > 0) {
                content.append('\n');
            }
            content.append(describe(media.get(index)));
        }
        request.setContent(content.toString());
    }

    /** One-line human and model readable description of a part. */
    public static String describe(MessagePart part) {
        String type = part.getType();
        String name = part.getFileName().length() > 0 ? part.getFileName() : "unnamed";
        if (MessagePart.IMAGE.equals(type)) {
            return "[image: " + name + mediaSuffix(part) + "]";
        }
        if (MessagePart.AUDIO.equals(type)) {
            return "[audio: " + name + mediaSuffix(part) + "]";
        }
        if (MessagePart.VIDEO.equals(type)) {
            return "[video: " + name + mediaSuffix(part) + "]";
        }
        if (MessagePart.DOCUMENT.equals(type)) {
            return "[document: " + name + mediaSuffix(part) + "]";
        }
        return "[" + type + ": " + name + mediaSuffix(part) + "]";
    }

    private static String mediaSuffix(MessagePart part) {
        StringBuilder suffix = new StringBuilder();
        if (part.getMediaType().length() > 0) {
            suffix.append(", ").append(part.getMediaType());
        }
        if (part.getByteSize() > 0) {
            suffix.append(", ").append(part.getByteSize()).append(" bytes");
        }
        return suffix.toString();
    }

    /** Truncates to a ceiling, marking that the value was cut. */
    public static String bounded(String value, int max) {
        if (value == null) {
            return "";
        }
        if (value.length() <= max) {
            return value;
        }
        String marker = "...[truncated]";
        int keep = max - marker.length();
        if (keep < 0) {
            return value.substring(0, max);
        }
        return value.substring(0, keep) + marker;
    }

    private static String firstNonEmpty(String candidate, String fallback) {
        if (candidate != null && candidate.length() > 0) {
            return candidate;
        }
        return fallback;
    }

    private static String value(String text) {
        return text == null ? "" : text;
    }

    private static long parseLong(String text) {
        if (text == null || text.length() == 0) {
            return 0L;
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException error) {
            return 0L;
        }
    }
}
