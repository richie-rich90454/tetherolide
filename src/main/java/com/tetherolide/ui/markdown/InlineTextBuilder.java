package com.tetherolide.ui.markdown;

import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

/** Renders inline Markdown spans into coalesced, styled Text nodes. */
final class InlineTextBuilder {

    private static final char[] ESCAPABLE = {
        '\\', '`', '*', '_', '[', ']', '(', ')', '#', '>', '-', '+', '.', '!', '|', '~'
    };

    private final NodeBudget budget;
    private final TextFlow target;

    InlineTextBuilder(NodeBudget budgetValue, TextFlow targetValue) {
        this.budget = budgetValue;
        this.target = targetValue;
    }

    void append(String text) {
        append(text, false, false, false, null);
    }

    private void append(String text, boolean bold, boolean italic,
                        boolean code, String linkUrl) {
        StringBuilder literal = new StringBuilder();
        int index = 0;
        while (index < text.length() && !budget.isExhausted()) {
            char current = text.charAt(index);
            if (current == '\\' && index + 1 < text.length()) {
                char escaped = text.charAt(index + 1);
                if (isEscapable(escaped)) {
                    literal.append(escaped);
                    index += 2;
                    continue;
                }
                literal.append('\\');
                index++;
                continue;
            }
            if (current == '`' && !code) {
                int closing = nextRun(text, '`', 1, index + 1);
                if (closing >= 0) {
                    flush(literal, bold, italic, code, linkUrl);
                    append(text.substring(index + 1, closing), bold, italic, true, linkUrl);
                    index = closing + 1;
                    continue;
                }
            }
            if ((current == '*' || current == '_') && !code) {
                int run = runLength(text, index, current);
                if (run >= 1 && run <= 3) {
                    int closing = nextRun(text, current, run, index + run);
                    if (closing >= 0) {
                        flush(literal, bold, italic, code, linkUrl);
                        append(text.substring(index + run, closing),
                            bold || run >= 2, italic || run != 2, code, linkUrl);
                        index = closing + run;
                        continue;
                    }
                }
            }
            if (current == '[' && !code) {
                int split = text.indexOf("](", index + 1);
                int closing = split < 0 ? -1 : text.indexOf(')', split + 2);
                if (closing > split + 2) {
                    String label = text.substring(index + 1, split);
                    String url = text.substring(split + 2, closing);
                    flush(literal, bold, italic, code, linkUrl);
                    append(label, bold, italic, code, url);
                    index = closing + 1;
                    continue;
                }
            }
            literal.append(current);
            index++;
        }
        flush(literal, bold, italic, code, linkUrl);
    }

    private void flush(StringBuilder literal, boolean bold, boolean italic,
                       boolean code, String linkUrl) {
        if (literal.length() == 0) {
            return;
        }
        emit(literal.toString(), bold, italic, code, linkUrl);
        literal.setLength(0);
    }

    private void emit(String value, boolean bold, boolean italic,
                      boolean code, String linkUrl) {
        if (value.length() == 0 || !budget.take()) {
            return;
        }
        Text text = new Text(value);
        text.getStyleClass().add("md-text");
        if (bold) {
            text.getStyleClass().add("md-bold");
        }
        if (italic) {
            text.getStyleClass().add("md-italic");
        }
        if (code) {
            text.getStyleClass().add("md-inline-code");
        }
        if (linkUrl != null && linkUrl.length() > 0) {
            text.getStyleClass().add("md-link");
            // Text nodes carry the URL so no browser engine or control skin is needed.
            text.setUserData(linkUrl);
        }
        target.getChildren().add(text);
    }

    private static int runLength(String text, int index, char marker) {
        int length = 0;
        while (index + length < text.length() && text.charAt(index + length) == marker) {
            length++;
        }
        return length;
    }

    private static int nextRun(String text, char marker, int length, int from) {
        int index = from;
        while (index < text.length()) {
            if (text.charAt(index) != marker) {
                index++;
                continue;
            }
            int start = index;
            while (index < text.length() && text.charAt(index) == marker) {
                index++;
            }
            if (index - start == length) {
                return start;
            }
        }
        return -1;
    }

    private static boolean isEscapable(char value) {
        for (int index = 0; index < ESCAPABLE.length; index++) {
            if (ESCAPABLE[index] == value) {
                return true;
            }
        }
        return false;
    }
}
