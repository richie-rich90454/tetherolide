package com.tetherolide.provider;

import com.tetherolide.domain.StructuredPart;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Builds {@link InferenceChunk#STRUCTURED_DELTA} chunks from JSON a protocol really
 * returned, and preserves the provider fields the adapters did not consume.
 *
 * <p>A structured delta is only produced from JSON text supplied by the provider:
 * tool argument fragments, structured text fragments, or a mapped structured field.
 * Plain text is never reinterpreted as JSON.</p>
 */
final class StructuredOutput {

    /** Version of the shape written into the chunk provider metadata. */
    static final int SCHEMA_VERSION = 1;
    /** Schema id for a JSON text stream. */
    static final String TEXT_SCHEMA = "text.json.v1";
    /** Schema id for accumulated tool call arguments. */
    static final String TOOL_ARGUMENTS_SCHEMA = "tool.arguments.v1";

    private StructuredOutput() {
    }

    /** One bounded structured fragment carrying its schema id and shape version. */
    static InferenceChunk delta(String schemaId, String fragment) {
        InferenceChunk chunk = new InferenceChunk();
        chunk.setType(InferenceChunk.STRUCTURED_DELTA);
        chunk.setSchemaId(schemaId);
        chunk.setStructuredJson(fragment);
        chunk.setMetadataSchemaVersion(SCHEMA_VERSION);
        return chunk;
    }

    /** A structured fragment that also preserves the unknown fields of its source. */
    static InferenceChunk delta(String schemaId, String fragment, Map<String, String> source,
            String[] known) {
        InferenceChunk chunk = delta(schemaId, fragment);
        preserveUnknown(chunk, source, known);
        return chunk;
    }

    /** True when the fragment opens a JSON object or array, ignoring leading space. */
    static boolean opensJson(String fragment) {
        if (fragment == null) {
            return false;
        }
        for (int index = 0; index < fragment.length(); index++) {
            char current = fragment.charAt(index);
            if (!Character.isWhitespace(current)) {
                return current == '{' || current == '[';
            }
        }
        return false;
    }

    /** Stores the unconsumed fields of a provider object on the chunk, bounded. */
    static void preserveUnknown(InferenceChunk chunk, Map<String, String> source,
            String[] known) {
        if (chunk == null || source == null || source.size() == 0) {
            return;
        }
        chunk.setProviderJson(unknownFields(source, known));
        chunk.setMetadataSchemaVersion(SCHEMA_VERSION);
    }

    /**
     * Compact JSON of every field not named in {@code known}. Keys are sorted so the
     * stored payload is deterministic; scalars are quoted unless they look like a
     * number, boolean or null, and nested objects or arrays are kept raw.
     */
    static String unknownFields(Map<String, String> source, String[] known) {
        List<String> keys = new ArrayList<String>(source.keySet());
        Collections.sort(keys);
        StringBuilder result = new StringBuilder();
        result.append('{');
        boolean first = true;
        for (int index = 0; index < keys.size(); index++) {
            String key = keys.get(index);
            if (contains(known, key)) {
                continue;
            }
            if (!first) {
                result.append(',');
            }
            first = false;
            result.append(Json.quote(key));
            result.append(':');
            result.append(rawOrQuoted(source.get(key)));
        }
        result.append('}');
        return InferenceChunk.truncate(result.toString(), StructuredPart.MAX_PROVIDER_CHARS);
    }

    private static boolean contains(String[] values, String wanted) {
        if (values == null) {
            return false;
        }
        for (int index = 0; index < values.length; index++) {
            if (values[index].equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    private static String rawOrQuoted(String value) {
        if (value == null) {
            return "null";
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return value;
        }
        if ("true".equals(trimmed) || "false".equals(trimmed) || "null".equals(trimmed)) {
            return trimmed;
        }
        if (isNumber(trimmed)) {
            return trimmed;
        }
        return Json.quote(value);
    }

    private static boolean isNumber(String value) {
        if (value.length() == 0) {
            return false;
        }
        try {
            Double.parseDouble(value);
            return true;
        } catch (NumberFormatException notNumber) {
            return false;
        }
    }
}
