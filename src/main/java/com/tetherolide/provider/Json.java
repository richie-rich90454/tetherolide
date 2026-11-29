package com.tetherolide.provider;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Small JSON helper built on the Jackson Core streaming API. */
public final class Json {

    private static final JsonFactory FACTORY = new JsonFactory();
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private Json() {
    }

    public static JsonFactory factory() {
        return FACTORY;
    }

    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder result = new StringBuilder(value.length() + 16);
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '"') {
                result.append("\\\"");
            } else if (current == '\\') {
                result.append("\\\\");
            } else if (current == '\b') {
                result.append("\\b");
            } else if (current == '\f') {
                result.append("\\f");
            } else if (current == '\n') {
                result.append("\\n");
            } else if (current == '\r') {
                result.append("\\r");
            } else if (current == '\t') {
                result.append("\\t");
            } else if (current < 0x20) {
                result.append("\\u00");
                result.append(HEX[current >> 4]);
                result.append(HEX[current & 0x0F]);
            } else {
                result.append(current);
            }
        }
        return result.toString();
    }

    public static String quote(String value) {
        return "\"" + escape(value) + "\"";
    }

    /** Reads one JSON object; nested values are kept as compact JSON text. */
    public static Map<String, String> object(String json) throws IOException {
        Map<String, String> result = new HashMap<String, String>();
        if (json == null || json.length() == 0) {
            throw new IOException("JSON object text is missing");
        }
        JsonParser parser = FACTORY.createParser(json);
        try {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new IOException("Expected a JSON object");
            }
            JsonToken token = parser.nextToken();
            while (token != null && token != JsonToken.END_OBJECT) {
                String name = parser.getCurrentName();
                JsonToken valueToken = parser.nextToken();
                result.put(name, readValue(parser, valueToken));
                token = parser.nextToken();
            }
            if (token == null) {
                throw new IOException("Truncated JSON object");
            }
            return result;
        } finally {
            parser.close();
        }
    }

    /** Reads one JSON array into compact text for each element. */
    public static List<String> elements(String json) throws IOException {
        ArrayList<String> result = new ArrayList<String>();
        if (json == null || json.length() == 0) {
            throw new IOException("JSON array text is missing");
        }
        JsonParser parser = FACTORY.createParser(json);
        try {
            if (parser.nextToken() != JsonToken.START_ARRAY) {
                throw new IOException("Expected a JSON array");
            }
            JsonToken token = parser.nextToken();
            while (token != null && token != JsonToken.END_ARRAY) {
                result.add(readValue(parser, token));
                token = parser.nextToken();
            }
            if (token == null) {
                throw new IOException("Truncated JSON array");
            }
            return result;
        } finally {
            parser.close();
        }
    }

    public static String field(String json, String name) throws IOException {
        String value = object(json).get(name);
        return value == null ? "" : value;
    }

    public static String stringify(Map<String, String> fields) {
        StringBuilder result = new StringBuilder();
        result.append('{');
        boolean first = true;
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            if (!first) {
                result.append(',');
            }
            first = false;
            result.append(quote(entry.getKey()));
            result.append(':');
            result.append(quote(entry.getValue()));
        }
        result.append('}');
        return result.toString();
    }

    public static long number(String value, long fallback) {
        if (value == null || value.length() == 0) {
            return fallback;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException first) {
            try {
                return (long) Double.parseDouble(value.trim());
            } catch (NumberFormatException second) {
                return fallback;
            }
        }
    }

    public static boolean bool(String value) {
        return value != null && "true".equalsIgnoreCase(value.trim());
    }

    private static String readValue(JsonParser parser, JsonToken token) throws IOException {
        if (token == null) {
            throw new IOException("Truncated JSON value");
        }
        if (token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY) {
            StringWriter output = new StringWriter();
            JsonGenerator generator = FACTORY.createGenerator(output);
            try {
                generator.copyCurrentStructure(parser);
            } finally {
                generator.close();
            }
            return output.toString();
        }
        if (token == JsonToken.VALUE_NULL) {
            return "";
        }
        return parser.getText();
    }
}
