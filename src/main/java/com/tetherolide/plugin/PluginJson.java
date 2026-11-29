package com.tetherolide.plugin;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.io.StringWriter;

/** Small JSON helpers for plugin messages; no databind dependency. */
public final class PluginJson {

    private static final JsonFactory FACTORY = new JsonFactory();

    private PluginJson() {
    }

    public static String quote(String value) {
        if (value == null) {
            return "\"\"";
        }
        StringBuilder builder = new StringBuilder(value.length() + 16);
        builder.append('"');
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '"' || current == '\\') {
                builder.append('\\').append(current);
            } else if (current == '\n') {
                builder.append("\\n");
            } else if (current == '\r') {
                builder.append("\\r");
            } else if (current == '\t') {
                builder.append("\\t");
            } else if (current < 0x20) {
                builder.append("\\u00").append(hex(current >> 4)).append(hex(current & 0x0f));
            } else {
                builder.append(current);
            }
        }
        return builder.append('"').toString();
    }

    /** Reads a top-level scalar field as text; returns empty text when absent. */
    public static String field(String json, String key) {
        if (json == null) {
            return "";
        }
        try {
            JsonParser parser = FACTORY.createParser(json);
            try {
                while (parser.nextToken() != null) {
                    if (parser.currentToken() != JsonToken.FIELD_NAME) {
                        continue;
                    }
                    String name = parser.currentName();
                    JsonToken value = parser.nextToken();
                    if (!key.equals(name)) {
                        if (value == JsonToken.START_OBJECT || value == JsonToken.START_ARRAY) {
                            parser.skipChildren(); // why: nested fields are never top-level fields
                        }
                        continue;
                    }
                    if (isScalar(value)) {
                        return parser.getText();
                    }
                    if (value == JsonToken.START_OBJECT || value == JsonToken.START_ARRAY) {
                        parser.skipChildren();
                    }
                    return "";
                }
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return "";
        }
        return "";
    }

    /** Copies one top-level field value into its exact JSON text. */
    public static String extractRaw(String json, String key) {
        if (json == null) {
            return "";
        }
        try {
            JsonParser parser = FACTORY.createParser(json);
            try {
                while (parser.nextToken() != null) {
                    if (parser.currentToken() != JsonToken.FIELD_NAME) {
                        continue;
                    }
                    String name = parser.currentName();
                    JsonToken value = parser.nextToken();
                    if (value == null) {
                        return "";
                    }
                    if (!key.equals(name)) {
                        if (value == JsonToken.START_OBJECT || value == JsonToken.START_ARRAY) {
                            parser.skipChildren(); // why: nested values must not be mistaken for root values
                        }
                        continue;
                    }
                    StringWriter output = new StringWriter();
                    JsonGenerator generator = FACTORY.createGenerator(output);
                    try {
                        generator.copyCurrentStructure(parser);
                        generator.flush();
                    } finally {
                        generator.close();
                    }
                    return output.toString();
                }
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return "";
        }
        return "";
    }

    private static boolean isScalar(JsonToken token) {
        return token == JsonToken.VALUE_STRING || token == JsonToken.VALUE_NUMBER_INT
            || token == JsonToken.VALUE_NUMBER_FLOAT || token == JsonToken.VALUE_TRUE
            || token == JsonToken.VALUE_FALSE || token == JsonToken.VALUE_NULL;
    }

    private static char hex(int value) {
        if (value < 10) {
            return (char) ('0' + value);
        }
        return (char) ('a' + value - 10);
    }
}
