package com.tetherolide.tool;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Flat JSON object of string arguments for one tool call. */
public final class Arguments {

    private final Map<String, String> values;

    public Arguments() {
        this.values = new HashMap<String, String>();
    }

    public static Arguments parse(String json) throws IOException {
        Arguments arguments = new Arguments();
        if (json == null || json.trim().length() == 0) {
            return arguments;
        }
        JsonParser parser = new JsonFactory().createParser(json);
        try {
            JsonToken token = parser.nextToken();
            if (token != JsonToken.START_OBJECT) {
                throw new IOException("tool arguments must be a JSON object");
            }
            while (true) {
                token = parser.nextToken();
                if (token == JsonToken.END_OBJECT) {
                    break;
                }
                if (token == null) {
                    throw new IOException("unterminated tool arguments");
                }
                if (token != JsonToken.FIELD_NAME) {
                    throw new IOException("tool arguments must contain named string fields");
                }
                String name = parser.currentName();
                token = parser.nextToken();
                if (token != JsonToken.VALUE_STRING) {
                    throw new IOException("tool argument '" + name + "' must be a string");
                }
                arguments.values.put(name, parser.getText());
            }
            return arguments;
        } finally {
            parser.close();
        }
    }

    public String get(String name) {
        return this.values.get(name);
    }

    public String require(String name) {
        String value = this.values.get(name);
        if (value == null || value.length() == 0) {
            return null; // why: an absent or empty argument is not required
        }
        return value;
    }

    public int integer(String name, int fallback, int maximum) {
        String value = this.values.get(name);
        if (value == null || value.length() == 0) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1) {
                return fallback;
            }
            return parsed > maximum ? maximum : parsed;
        } catch (NumberFormatException error) {
            return fallback;
        }
    }
}
