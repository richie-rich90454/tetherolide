package com.tetherolide.context;

/**
 * Canonical text policy for the stable prefix.
 *
 * <p>Identical logical inputs must serialize to identical bytes so a provider-side
 * prompt cache can match on the prefix. The policy is deliberately small and
 * deterministic:</p>
 *
 * <ol>
 *   <li>Line endings are normalized to {@code \n}.</li>
 *   <li>Trailing whitespace is removed from every line.</li>
 *   <li>Runs of blank lines collapse to one blank line.</li>
 *   <li>The whole value is trimmed.</li>
 *   <li>JSON values are re-emitted with object keys sorted and no insignificant
 *       whitespace. Numbers and string contents are left exactly as written.</li>
 * </ol>
 *
 * <p>A value that is not valid JSON is treated as plain text and only receives
 * the whitespace rules. Component order is fixed separately by
 * {@link StablePrefix}, not by this class.</p>
 */
public final class CanonicalText {

    private static final com.fasterxml.jackson.core.JsonFactory JSON_FACTORY =
        new com.fasterxml.jackson.core.JsonFactory();

    private CanonicalText() {
    }

    public static String normalize(String text) {
        if (text == null || text.length() == 0) {
            return "";
        }
        String unified = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = unified.split("\n", -1);
        StringBuilder out = new StringBuilder(unified.length());
        int blankRun = 0;
        for (int index = 0; index < lines.length; index++) {
            String line = trimTrailing(lines[index]);
            if (line.length() == 0) {
                blankRun++;
                continue;
            }
            if (blankRun > 0 && out.length() > 0) {
                out.append('\n');
            }
            blankRun = 0;
            out.append(line).append('\n');
        }
        return trimTrailing(out.toString()).trim();
    }

    public static String canonicalJson(String json) {
        if (json == null || json.trim().length() == 0) {
            return "";
        }
        com.fasterxml.jackson.core.JsonParser parser = null;
        try {
            parser = JSON_FACTORY.createParser(json);
            if (parser.nextToken() == null) {
                return "";
            }
            return canonicalValue(parser);
        } catch (java.io.IOException error) {
            return normalize(json);
        } finally {
            closeQuietly(parser);
        }
    }

    private static String canonicalValue(com.fasterxml.jackson.core.JsonParser parser)
            throws java.io.IOException {
        com.fasterxml.jackson.core.JsonToken token = parser.currentToken();
        if (token == com.fasterxml.jackson.core.JsonToken.START_OBJECT) {
            java.util.TreeMap<String, String> fields =
                new java.util.TreeMap<String, String>();
            while (parser.nextToken() == com.fasterxml.jackson.core.JsonToken.FIELD_NAME) {
                String name = parser.currentName();
                parser.nextToken();
                fields.put(name, canonicalValue(parser));
            }
            StringBuilder out = new StringBuilder("{");
            java.util.Iterator<java.util.Map.Entry<String, String>> iterator =
                fields.entrySet().iterator();
            boolean first = true;
            while (iterator.hasNext()) {
                java.util.Map.Entry<String, String> entry = iterator.next();
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append(quote(entry.getKey())).append(':').append(entry.getValue());
            }
            return out.append('}').toString();
        }
        if (token == com.fasterxml.jackson.core.JsonToken.START_ARRAY) {
            StringBuilder out = new StringBuilder("[");
            boolean first = true;
            while (parser.nextToken() != com.fasterxml.jackson.core.JsonToken.END_ARRAY) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append(canonicalValue(parser));
            }
            return out.append(']').toString();
        }
        if (token == com.fasterxml.jackson.core.JsonToken.VALUE_STRING) {
            return quote(parser.getText());
        }
        if (token == com.fasterxml.jackson.core.JsonToken.VALUE_TRUE) {
            return "true";
        }
        if (token == com.fasterxml.jackson.core.JsonToken.VALUE_FALSE) {
            return "false";
        }
        if (token == com.fasterxml.jackson.core.JsonToken.VALUE_NULL) {
            return "null";
        }
        return parser.getText();
    }

    private static String quote(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '"' || current == '\\') {
                out.append('\\').append(current);
            } else if (current == '\n') {
                out.append("\\n");
            } else if (current == '\t') {
                out.append("\\t");
            } else if (current == '\r') {
                out.append("\\r");
            } else if (current < 0x20) {
                out.append("\\u");
                String hex = Integer.toHexString(current);
                for (int pad = hex.length(); pad < 4; pad++) {
                    out.append('0');
                }
                out.append(hex);
            } else {
                out.append(current);
            }
        }
        return out.append('"').toString();
    }

    private static void closeQuietly(com.fasterxml.jackson.core.JsonParser parser) {
        if (parser == null) {
            return;
        }
        try {
            parser.close();
        } catch (java.io.IOException ignored) {
            // Closing a read-only parser has no side effects to report.
        }
    }

    private static String trimTrailing(String value) {
        int end = value.length();
        while (end > 0 && Character.isWhitespace(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end);
    }
}
