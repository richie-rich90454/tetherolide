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
        String needle = "\"" + key + "\"";
        return text.indexOf(needle, from);
    }

    private static String readStringAfterField(String text, int fieldPosition, String key) {
        int colon = text.indexOf(':', fieldPosition + key.length() + 2);
        if (colon < 0) {
            return null;
        }
        int opening = text.indexOf('"', colon + 1);
        while (opening >= 0 && opening > 0 && text.charAt(opening - 1) == '\\') {
            opening = text.indexOf('"', opening + 1);
        }
        if (opening < 0) {
            return null;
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
}
