package com.tetherolide.ui.chat;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.domain.Conversation;
import com.tetherolide.provider.Json;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Free-form conversation tags kept inside the existing metadata JSON. Other metadata
 * fields are copied through untouched, so no schema change is needed.
 */
public final class ConversationTags {

    public static final int MAX_TAGS = 20;
    public static final int MAX_TAG_CHARS = 40;
    private static final String FIELD = "tags";

    private ConversationTags() {
    }

    /** Splits comma or newline separated input, trims, dedupes case-insensitively, and bounds. */
    public static ArrayList<String> parse(String input) {
        ArrayList<String> tags = new ArrayList<String>();
        if (input == null) {
            return tags;
        }
        int start = 0;
        for (int index = 0; index <= input.length(); index++) {
            boolean boundary = index == input.length()
                || input.charAt(index) == ',' || input.charAt(index) == '\n';
            if (!boundary) {
                continue;
            }
            tags = addTag(tags, input.substring(start, index));
            start = index + 1;
        }
        return tags;
    }

    /** Adds one tag when it is new and there is room; returns the same list for chaining. */
    public static ArrayList<String> addTag(List<String> tags, String tag) {
        ArrayList<String> result = new ArrayList<String>();
        if (tags != null) {
            result.addAll(tags);
        }
        String cleaned = clean(tag);
        if (cleaned.length() == 0 || result.size() >= MAX_TAGS || contains(result, cleaned)) {
            return result;
        }
        result.add(cleaned);
        return result;
    }

    public static ArrayList<String> removeTag(List<String> tags, String tag) {
        ArrayList<String> result = new ArrayList<String>();
        if (tags == null) {
            return result;
        }
        String cleaned = clean(tag);
        for (int index = 0; index < tags.size(); index++) {
            if (!tags.get(index).equalsIgnoreCase(cleaned)) {
                result.add(tags.get(index));
            }
        }
        return result;
    }

    public static boolean contains(List<String> tags, String tag) {
        if (tags == null || tag == null) {
            return false;
        }
        for (int index = 0; index < tags.size(); index++) {
            if (tags.get(index).equalsIgnoreCase(tag.trim())) {
                return true;
            }
        }
        return false;
    }

    /** Reads the tags array out of a metadata object; anything malformed reads as empty. */
    public static ArrayList<String> tagsOf(String metadataJson) {
        ArrayList<String> tags = new ArrayList<String>();
        if (metadataJson == null || metadataJson.trim().length() == 0) {
            return tags;
        }
        try {
            JsonParser parser = Json.factory().createParser(metadataJson);
            try {
                if (parser.nextToken() != JsonToken.START_OBJECT) {
                    return tags;
                }
                JsonToken token = parser.nextToken();
                while (token == JsonToken.FIELD_NAME) {
                    String name = parser.currentName();
                    token = parser.nextToken();
                    if (FIELD.equals(name) && token == JsonToken.START_ARRAY) {
                        tags = readTagArray(parser, tags);
                    } else {
                        parser.skipChildren();
                    }
                    token = parser.nextToken();
                }
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            tags.clear();
        }
        return tags;
    }

    /** Consumes a JSON array of strings, adding each as a tag. */
    private static ArrayList<String> readTagArray(JsonParser parser, ArrayList<String> tags)
            throws IOException {
        JsonToken item = parser.nextToken();
        while (item == JsonToken.VALUE_STRING) {
            tags = addTag(tags, parser.getText());
            item = parser.nextToken();
        }
        return tags;
    }

    /** Rewrites only the tags field, preserving every other metadata field verbatim. */
    public static String withTags(String metadataJson, List<String> tags) {
        ArrayList<String> cleaned = new ArrayList<String>();
        if (tags != null) {
            for (int index = 0; index < tags.size() && cleaned.size() < MAX_TAGS; index++) {
                cleaned = addTag(cleaned, tags.get(index));
            }
        }
        StringWriter output = new StringWriter();
        try {
            JsonGenerator generator = Json.factory().createGenerator(output);
            try {
                generator.writeStartObject();
                copyOtherFields(generator, metadataJson);
                if (cleaned.size() > 0) {
                    generator.writeArrayFieldStart(FIELD);
                    for (int index = 0; index < cleaned.size(); index++) {
                        generator.writeString(cleaned.get(index));
                    }
                    generator.writeEndArray();
                }
                generator.writeEndObject();
            } finally {
                generator.close();
            }
            return output.toString();
        } catch (IOException error) {
            return tagsOnly(cleaned);
        }
    }

    /** True when the tag filter is empty or the conversation carries the tag. */
    public static boolean matchesTagFilter(Conversation conversation, String tag) {
        String needle = tag == null ? "" : tag.trim();
        if (needle.length() == 0) {
            return true;
        }
        if (conversation == null) {
            return false;
        }
        return contains(tagsOf(conversation.getMetadataJson()), needle);
    }

    public static String summarize(List<String> tags) {
        if (tags == null || tags.size() == 0) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < tags.size(); index++) {
            if (index > 0) {
                text.append(", ");
            }
            text.append(tags.get(index));
        }
        return text.toString();
    }

    private static void copyOtherFields(JsonGenerator generator, String metadataJson)
            throws IOException {
        if (metadataJson == null || metadataJson.trim().length() == 0) {
            return;
        }
        JsonParser parser = Json.factory().createParser(metadataJson);
        try {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                return;
            }
            JsonToken token = parser.nextToken();
            while (token == JsonToken.FIELD_NAME) {
                String name = parser.currentName();
                parser.nextToken();
                if (FIELD.equals(name)) {
                    parser.skipChildren();
                } else {
                    generator.writeFieldName(name);
                    generator.copyCurrentStructure(parser);
                }
                token = parser.nextToken();
            }
        } finally {
            parser.close();
        }
    }

    private static String tagsOnly(List<String> tags) {
        StringBuilder json = new StringBuilder();
        json.append('{');
        if (tags.size() > 0) {
            json.append("\"").append(FIELD).append("\":[");
            for (int index = 0; index < tags.size(); index++) {
                if (index > 0) {
                    json.append(',');
                }
                json.append(Json.quote(tags.get(index)));
            }
            json.append(']');
        }
        json.append('}');
        return json.toString();
    }

    private static String clean(String tag) {
        String trimmed = tag == null ? "" : tag.trim();
        if (trimmed.length() > MAX_TAG_CHARS) {
            trimmed = trimmed.substring(0, MAX_TAG_CHARS);
        }
        return trimmed;
    }

    /** Case is preserved for display, but duplicates are compared without it. */
    static boolean sameTag(String first, String second) {
        return first != null && second != null
            && first.toLowerCase(Locale.ROOT).equals(second.toLowerCase(Locale.ROOT));
    }
}
