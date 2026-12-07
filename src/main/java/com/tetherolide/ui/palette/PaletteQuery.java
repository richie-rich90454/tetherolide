package com.tetherolide.ui.palette;

/** Normalizes and bounds palette query text before it reaches matching or search. */
public final class PaletteQuery {

    /** Longest normalized query kept; the rest is dropped. */
    public static final int MAX_LENGTH = 200;

    private PaletteQuery() {
    }

    /** Lowercases, collapses whitespace and truncates to {@link #MAX_LENGTH}. */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        boolean pendingSpace = false;
        for (int index = 0; index < raw.length(); index++) {
            char current = raw.charAt(index);
            if (Character.isWhitespace(current)) {
                if (builder.length() > 0) {
                    pendingSpace = true;
                }
            } else {
                if (pendingSpace) {
                    builder.append(' ');
                    pendingSpace = false;
                }
                builder.append(Character.toLowerCase(current));
            }
        }
        if (builder.length() > MAX_LENGTH) {
            builder.setLength(MAX_LENGTH);
        }
        return builder.toString();
    }

    /** True when the text still has something to match after normalization. */
    public static boolean isValid(String raw) {
        return normalize(raw).length() > 0;
    }
}
