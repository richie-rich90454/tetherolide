package com.tetherolide.ui.providers;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/** Reads query-style parameters from a pasted redirect URL. */
final class OAuthParameters {

    private OAuthParameters() {
    }

    static String value(String text, String name) {
        if (text == null || name == null || name.length() == 0) {
            return "";
        }
        int index = 0;
        while (index < text.length()) {
            int found = text.indexOf(name, index);
            if (found < 0) {
                return "";
            }
            int equals = found + name.length();
            boolean boundary = found == 0
                || text.charAt(found - 1) == '?' || text.charAt(found - 1) == '&'
                || text.charAt(found - 1) == '#';
            if (boundary && equals < text.length() && text.charAt(equals) == '=') {
                int end = equals + 1;
                while (end < text.length() && text.charAt(end) != '&' && text.charAt(end) != '#') {
                    end++;
                }
                return decode(text.substring(equals + 1, end));
            }
            index = equals;
        }
        return "";
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException malformed) {
            return value;
        }
    }
}
