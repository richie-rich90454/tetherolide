package com.tetherolide.tool;

/** Minimal JSON string escaping for tool output. */
public final class Json {

    private Json() {
    }

    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder text = new StringBuilder(value.length() + 16);
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '"') {
                text.append("\\\"");
            } else if (current == '\\') {
                text.append("\\\\");
            } else if (current == '\n') {
                text.append("\\n");
            } else if (current == '\r') {
                text.append("\\r");
            } else if (current == '\t') {
                text.append("\\t");
            } else if (current < 0x20) {
                text.append("\\u00").append(hex(current >> 4)).append(hex(current & 0x0f));
            } else {
                text.append(current);
            }
        }
        return text.toString();
    }

    private static char hex(int value) {
        if (value < 10) {
            return (char) ('0' + value);
        }
        return (char) ('a' + value - 10);
    }
}
