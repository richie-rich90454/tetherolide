package com.tetherolide.agent;

import java.util.ArrayList;
import java.util.List;

/** Minimal tolerant extraction of tool calls from streamed provider fragments. */
public final class AgentJson {

    private AgentJson() {
    }

    public static List<ToolInvocation> extractCalls(String text) {
        ArrayList<ToolInvocation> calls = new ArrayList<ToolInvocation>();
        if (text == null || text.length() == 0) {
            return calls;
        }
        int index = 0;
        while (index < text.length()) {
            int nameStart = findField(text, "name", index);
            if (nameStart < 0) {
                break;
            }
            String name = readStringAfterField(text, nameStart, "name");
            int argsStart = findField(text, "arguments", nameStart);
            String arguments = "{}";
            if (argsStart >= 0) {
                arguments = readStringAfterField(text, argsStart, "arguments");
                if (arguments == null || arguments.length() == 0) {
                    arguments = "{}";
                }
            }
            if (name != null && name.length() > 0) {
                calls.add(new ToolInvocation(name, arguments));
            }
            index = nameStart + 5;
        }
        return calls;
    }

    /** Reads an unquoted numeric field; returns -1 when absent or malformed. */
    public static int number(String text, String key) {
        int position = findField(text, key, 0);
        if (position < 0) {
            return -1;
        }
        int colon = text.indexOf(':', position + key.length() + 2);
        if (colon < 0) {
            return -1;
        }
        int index = colon + 1;
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        int start = index;
        while (index < text.length() && Character.isDigit(text.charAt(index))) {
            index++;
        }
        if (start == index) {
            return -1;
        }
        try {
            return Integer.parseInt(text.substring(start, index));
        } catch (NumberFormatException error) {
            return -1;
        }
    }

    /** Reads an unquoted boolean field; false when absent or malformed. */
    public static boolean flag(String text, String key) {
        int position = findField(text, key, 0);
        if (position < 0) {
            return false;
        }
        int colon = text.indexOf(':', position + key.length() + 2);
        if (colon < 0) {
            return false;
        }
        int index = colon + 1;
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return text.startsWith("true", index);
    }

    public static String field(String text, String key) {
        int position = findField(text, key, 0);
        if (position < 0) {
            return "";
        }
        String value = readStringAfterField(text, position, key);
        if (value == null) {
            return "";
        }
        return value;
    }

    private static int findField(String text, String key, int from) {
        if (text == null || key == null) {
            return -1;
        }
        String needle = "\"" + key + "\"";
        return text.indexOf(needle, from);
    }

    private static String readStringAfterField(String text, int fieldPosition, String key) {
        int colon = text.indexOf(':', fieldPosition + key.length() + 2);
        if (colon < 0) {
            return null; // why: no colon means the field is absent
        }
        int opening = text.indexOf('"', colon + 1);
        while (opening >= 0 && opening > 0 && text.charAt(opening - 1) == '\\') {
            opening = text.indexOf('"', opening + 1);
        }
        if (opening < 0) {
            return null; // why: no opening quote means the value is absent
        }
        StringBuilder value = new StringBuilder();
        int cursor = opening + 1;
        while (cursor < text.length()) {
            char current = text.charAt(cursor);
            if (current == '"') {
                break;
            }
            if (current == '\\' && cursor + 1 < text.length()) {
                char escaped = text.charAt(cursor + 1);
                if (escaped == 'n') {
                    value.append('\n');
                } else if (escaped == 't') {
                    value.append('\t');
                } else if (escaped == 'r') {
                    value.append('\r');
                } else {
                    value.append(escaped);
                }
                cursor += 2;
            } else {
                value.append(current);
                cursor++;
            }
        }
        return value.toString();
    }

    /** Quotes a string for the flat JSON objects used by agent metadata. */
    public static String quote(String value) {
        if (value == null) {
            return "\"\"";
        }
        StringBuilder builder = new StringBuilder("\"");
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
            } else {
                builder.append(current);
            }
        }
        return builder.append('"').toString();
    }

    /** Returns the opening bracket of a named array, or -1 when absent. */
    public static int arrayStart(String text, String key) {
        if (text == null || key == null) {
            return -1;
        }
        int position = findField(text, key, 0);
        if (position < 0) {
            return -1;
        }
        return text.indexOf('[', position + key.length() + 2);
    }

    /** Returns each top-level object inside an array as raw JSON text. */
    public static ArrayList<String> objectsBetween(String text, int arrayStart) {
        ArrayList<String> result = new ArrayList<String>();
        if (text == null || arrayStart < 0 || arrayStart >= text.length()
            || text.charAt(arrayStart) != '[') {
            return result;
        }
        int cursor = arrayStart + 1;
        int depth = 0;
        int objectStart = -1;
        while (cursor < text.length()) {
            char current = text.charAt(cursor);
            if (current == '"') {
                cursor = skipQuoted(text, cursor);
                continue;
            }
            if (current == '{') {
                if (depth == 0) {
                    objectStart = cursor;
                }
                depth++;
            } else if (current == '}') {
                depth--;
                if (depth == 0 && objectStart >= 0) {
                    result.add(text.substring(objectStart, cursor + 1));
                    objectStart = -1;
                }
                if (depth < 0) {
                    break;
                }
            } else if (current == ']' && depth == 0) {
                break;
            }
            cursor++;
        }
        return result;
    }

    /** Returns every quoted element of a top-level string array. */
    public static ArrayList<String> stringArrayBetween(String text, int arrayStart) {
        ArrayList<String> result = new ArrayList<String>();
        if (text == null || arrayStart < 0 || arrayStart >= text.length()
            || text.charAt(arrayStart) != '[') {
            return result;
        }
        int cursor = arrayStart + 1;
        while (cursor < text.length()) {
            char current = text.charAt(cursor);
            if (current == ']') {
                break;
            }
            if (current == '"') {
                int end = skipQuoted(text, cursor);
                result.add(decodeQuoted(text, cursor, end));
                cursor = end;
            } else {
                cursor++;
            }
        }
        return result;
    }

    private static int skipQuoted(String text, int opening) {
        int cursor = opening + 1;
        while (cursor < text.length()) {
            char current = text.charAt(cursor);
            if (current == '\\') {
                cursor += 2;
                continue;
            }
            if (current == '"') {
                return cursor + 1;
            }
            cursor++;
        }
        return text.length();
    }

    private static String decodeQuoted(String text, int opening, int end) {
        StringBuilder value = new StringBuilder();
        int cursor = opening + 1;
        int limit = Math.min(end - 1, text.length());
        while (cursor < limit) {
            char current = text.charAt(cursor);
            if (current == '\\' && cursor + 1 < limit) {
                char escaped = text.charAt(cursor + 1);
                if (escaped == 'n') {
                    value.append('\n');
                } else if (escaped == 't') {
                    value.append('\t');
                } else if (escaped == 'r') {
                    value.append('\r');
                } else {
                    value.append(escaped);
                }
                cursor += 2;
            } else {
                value.append(current);
                cursor++;
            }
        }
        return value.toString();
    }
}
