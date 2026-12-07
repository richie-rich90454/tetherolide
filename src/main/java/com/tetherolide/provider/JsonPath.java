package com.tetherolide.provider;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Resolves a dot-separated path inside JSON text.
 *
 * A numeric segment indexes an array, for example
 * {@code choices.0.delta.content}. Objects and arrays resolve to their compact
 * JSON text; scalars resolve to their plain text. A missing path yields an
 * empty string, which lets optional mappings stay absent without failing.
 */
public final class JsonPath {

    private JsonPath() {
    }

    public static String resolve(String json, String path) throws IOException {
        if (json == null || json.length() == 0 || path == null || path.length() == 0) {
            return "";
        }
        String current = json;
        String[] parts = path.split("\\.");
        for (int index = 0; index < parts.length; index++) {
            String part = parts[index].trim();
            if (part.length() == 0 || current == null || current.length() == 0) {
                return "";
            }
            if (current.startsWith("{")) {
                Map<String, String> fields = Json.object(current);
                current = fields.get(part);
            } else if (current.startsWith("[")) {
                int position;
                try {
                    position = Integer.parseInt(part);
                } catch (NumberFormatException notAnIndex) {
                    return "";
                }
                List<String> elements = Json.elements(current);
                if (position < 0 || position >= elements.size()) {
                    return "";
                }
                current = elements.get(position);
            } else {
                return "";
            }
        }
        return current == null ? "" : current;
    }
}
