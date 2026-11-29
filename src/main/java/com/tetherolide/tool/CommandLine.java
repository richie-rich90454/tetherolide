package com.tetherolide.tool;

import java.util.ArrayList;
import java.util.List;

/** Quote-aware splitting into an explicit argument list; no shell expansion. */
public final class CommandLine {

    private CommandLine() {
    }

    public static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<String>();
        if (text == null) {
            return tokens;
        }
        StringBuilder current = new StringBuilder();
        boolean singleQuoted = false;
        boolean doubleQuoted = false;
        boolean started = false;
        for (int index = 0; index < text.length(); index++) {
            char value = text.charAt(index);
            if (value == '\\' && index + 1 < text.length() && !singleQuoted
                    && isEscapable(text.charAt(index + 1))) {
                index++;
                current.append(text.charAt(index));
                started = true;
            } else if (value == '\'' && !doubleQuoted) {
                singleQuoted = !singleQuoted;
                started = true;
            } else if (value == '"' && !singleQuoted) {
                doubleQuoted = !doubleQuoted;
                started = true;
            } else if (Character.isWhitespace(value) && !singleQuoted && !doubleQuoted) {
                if (started) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    started = false;
                }
            } else {
                current.append(value);
                started = true;
            }
        }
        if (started) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    private static boolean isEscapable(char value) {
        return value == '"' || value == '\'' || value == '\\'
                || Character.isWhitespace(value);
    }
}
