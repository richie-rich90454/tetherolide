package com.tetherolide.lab;

import java.util.ArrayList;

/** Aligns two outputs line by line and marks the lines that differ. */
public final class ComparisonDiff {

    private ComparisonDiff() {
    }

    public static ArrayList<DiffLine> diff(String left, String right) {
        ArrayList<String> leftLines = splitLines(left);
        ArrayList<String> rightLines = splitLines(right);
        int rows = Math.max(leftLines.size(), rightLines.size());
        ArrayList<DiffLine> result = new ArrayList<DiffLine>();
        for (int index = 0; index < rows; index++) {
            String leftText = index < leftLines.size() ? leftLines.get(index) : "";
            String rightText = index < rightLines.size() ? rightLines.get(index) : "";
            result.add(new DiffLine(index, leftText, rightText, !leftText.equals(rightText)));
        }
        return result;
    }

    /** True when both outputs have exactly the same lines. */
    public static boolean identical(String left, String right) {
        ArrayList<DiffLine> lines = diff(left, right);
        for (int index = 0; index < lines.size(); index++) {
            if (lines.get(index).isChanged()) {
                return false;
            }
        }
        return true;
    }

    private static ArrayList<String> splitLines(String text) {
        ArrayList<String> lines = new ArrayList<String>();
        String value = text == null ? "" : text;
        int start = 0;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) == '\n') {
                lines.add(value.substring(start, index));
                start = index + 1;
            }
        }
        lines.add(value.substring(start));
        return lines;
    }

    /** One aligned row: the left line, the right line and whether they differ. */
    public static final class DiffLine {

        private final int index;
        private final String leftText;
        private final String rightText;
        private final boolean changed;

        DiffLine(int indexValue, String leftValue, String rightValue, boolean changedValue) {
            this.index = indexValue;
            this.leftText = leftValue;
            this.rightText = rightValue;
            this.changed = changedValue;
        }

        public int getIndex() {
            return this.index;
        }

        public String getLeftText() {
            return this.leftText;
        }

        public String getRightText() {
            return this.rightText;
        }

        public boolean isChanged() {
            return this.changed;
        }
    }
}
