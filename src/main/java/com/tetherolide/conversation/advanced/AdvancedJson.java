package com.tetherolide.conversation.advanced;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Jackson Core helpers that keep nested JSON as verbatim field values. */
final class AdvancedJson {

    private static final JsonFactory FACTORY = new JsonFactory();

    private AdvancedJson() {
    }

    static Map<String, String> object(String json) throws IOException {
        LinkedHashMap<String, String> fields = new LinkedHashMap<String, String>();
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
                String name = parser.currentName();
                JsonToken valueToken = parser.nextToken();
                fields.put(name, readValue(parser, valueToken));
                token = parser.nextToken();
            }
            if (token == null) {
                throw new IOException("Truncated JSON object");
            }
            return fields;
        } finally {
            parser.close();
        }
    }

    static List<String> elements(String json) throws IOException {
        ArrayList<String> values = new ArrayList<String>();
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
                values.add(readValue(parser, token));
                token = parser.nextToken();
            }
            if (token == null) {
                throw new IOException("Truncated JSON array");
            }
            return values;
        } finally {
            parser.close();
        }
    }

    static String stringify(Map<String, String> fields) throws IOException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = FACTORY.createGenerator(output);
        try {
            generator.writeStartObject();
            for (Map.Entry<String, String> entry : fields.entrySet()) {
                generator.writeStringField(entry.getKey(), entry.getValue());
            }
            generator.writeEndObject();
            generator.flush();
            return output.toString();
        } finally {
            generator.close();
        }
    }

    private static String readValue(JsonParser parser, JsonToken token) throws IOException {
        if (token == null) {
            throw new IOException("Truncated JSON value");
        }
        if (token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY) {
            // Why: nested payloads are stored verbatim so unknown fields survive a round trip.
            StringWriter output = new StringWriter();
            JsonGenerator generator = FACTORY.createGenerator(output);
            try {
                generator.copyCurrentStructure(parser);
                generator.flush();
                return output.toString();
            } finally {
                generator.close();
            }
        }
        if (token == JsonToken.VALUE_NULL) {
            return "";
        }
        return parser.getText();
    }
}
