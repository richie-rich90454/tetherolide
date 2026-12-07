package com.tetherolide.tool;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Line-oriented unified diff between two files, or a file and supplied text. */
public final class DiffTool extends ToolBase {

    private static final long MAX_FILE_BYTES = 1024L * 1024L;
    private static final int MAX_TEXT_CHARS = 1024 * 1024;
    private static final int MAX_LINES = 2000;
    private static final int CONTEXT = 3;
    private static final int MAX_OUTPUT_CHARS = 64 * 1024;
    private static final int MAX_LINE_CHARS = 2000;

    public DiffTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "diff";
    }

    public String description() {
        return "Unified diff between two workspace files, or a workspace file and supplied text.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"},"
                + "\"other\":{\"type\":\"string\"},\"text\":{\"type\":\"string\"}},"
                + "\"required\":[\"path\"]}";
    }

    public ToolResult execute(String argumentsJson) {
        Arguments arguments;
        try {
            arguments = Arguments.parse(argumentsJson);
        } catch (IOException error) {
            return badArguments(error.getMessage());
        }
        String requested = arguments.require("path");
        if (requested == null) {
            return badArguments("path is required");
        }
        Path leftPath = resolve(requested);
        if (leftPath == null) {
            return ToolResult.failure("path escapes the workspace or contains traversal");
        }
        String other = arguments.get("other");
        String text = arguments.get("text");
        boolean hasOther = other != null && other.length() > 0;
        if (!hasOther && text == null) {
            return badArguments("other or text is required");
        }

        String[] left;
        String[] right;
        String rightLabel;
        try {
            left = readLines(leftPath);
            if (left == null) {
                return ToolResult.failure("path is not a regular file or exceeds the diff limits");
            }
            if (hasOther) {
                Path rightPath = resolve(other);
                if (rightPath == null) {
                    return ToolResult.failure("other path escapes the workspace or contains traversal");
                }
                right = readLines(rightPath);
                if (right == null) {
                    return ToolResult.failure("other is not a regular file or exceeds the diff limits");
                }
                rightLabel = relative(rightPath);
            } else {
                right = splitLines(boundText(text));
                if (right == null) {
                    return ToolResult.failure("text exceeds the diff limits");
                }
                rightLabel = "text";
            }
        } catch (IOException error) {
            return ToolResult.failure("cannot read file: " + error.getMessage());
        }

        DiffResult result = unified(left, right, relative(leftPath), rightLabel);
        ToolResult toolResult = ToolResult.success(result.getText());
        toolResult.setDataJson("{\"added\":" + result.getAdded() + ",\"removed\":"
                + result.getRemoved() + ",\"truncated\":" + result.isTruncated() + "}");
        return toolResult;
    }

    private String[] readLines(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        if (Files.size(file) > MAX_FILE_BYTES) {
            return null;
        }
        return splitLines(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    private String boundText(String text) {
        if (text.length() > MAX_TEXT_CHARS) {
            return text.substring(0, MAX_TEXT_CHARS);
        }
        return text;
    }

    // shortcut: a missing final newline is not marked, add "\ No newline" markers if needed
    private String[] splitLines(String content) {
        String[] lines = content.split("\n", -1);
        int count = lines.length;
        if (count > 0 && lines[count - 1].length() == 0) {
            count--;
        }
        if (count > MAX_LINES) {
            return null;
        }
        String[] result = new String[count];
        for (int index = 0; index < count; index++) {
            String line = lines[index];
            if (line.length() > 0 && line.charAt(line.length() - 1) == '\r') {
                line = line.substring(0, line.length() - 1);
            }
            result[index] = line;
        }
        return result;
    }

    /**
     * Longest-common-subsequence diff. The DP table is bounded by MAX_LINES,
     * so a 2000 by 2000 pair needs about 16 MB.
     */
    private DiffResult unified(String[] left, String[] right, String leftLabel, String rightLabel) {
        int leftCount = left.length;
        int rightCount = right.length;
        int[][] table = new int[leftCount + 1][rightCount + 1];
        for (int row = leftCount - 1; row >= 0; row--) {
            for (int column = rightCount - 1; column >= 0; column--) {
                if (left[row].equals(right[column])) {
                    table[row][column] = table[row + 1][column + 1] + 1;
                } else {
                    table[row][column] = Math.max(table[row + 1][column], table[row][column + 1]);
                }
            }
        }

        int maxOps = leftCount + rightCount;
        char[] kind = new char[maxOps];
        String[] line = new String[maxOps];
        int size = 0;
        int row = 0;
        int column = 0;
        while (row < leftCount && column < rightCount) {
            if (left[row].equals(right[column])) {
                kind[size] = ' ';
                line[size] = left[row];
                size++;
                row++;
                column++;
            } else if (table[row + 1][column] >= table[row][column + 1]) {
                kind[size] = '-';
                line[size] = left[row];
                size++;
                row++;
            } else {
                kind[size] = '+';
                line[size] = right[column];
                size++;
                column++;
            }
        }
        while (row < leftCount) {
            kind[size] = '-';
            line[size] = left[row];
            size++;
            row++;
        }
        while (column < rightCount) {
            kind[size] = '+';
            line[size] = right[column];
            size++;
            column++;
        }

        HunkWriter writer = new HunkWriter();
        writer.append("--- a/" + leftLabel);
        writer.append("+++ b/" + rightLabel);

        int[] changes = new int[size];
        int changeCount = 0;
        int added = 0;
        int removed = 0;
        for (int index = 0; index < size; index++) {
            if (kind[index] != ' ') {
                changes[changeCount] = index;
                changeCount++;
                if (kind[index] == '+') {
                    added++;
                } else {
                    removed++;
                }
            }
        }

        int groupStart = 0;
        int emitted = 0;
        int oldSeen = 0;
        int newSeen = 0;
        while (groupStart < changeCount) {
            int groupEnd = groupStart;
            while (groupEnd + 1 < changeCount && changes[groupEnd + 1] - changes[groupEnd] <= 2 * CONTEXT + 1) {
                groupEnd++;
            }
            int start = changes[groupStart] - CONTEXT;
            if (start < emitted) {
                start = emitted;
            }
            if (start < 0) {
                start = 0;
            }
            int end = changes[groupEnd] + CONTEXT + 1;
            if (end > size) {
                end = size;
            }

            while (emitted < start) {
                if (kind[emitted] == ' ' || kind[emitted] == '-') {
                    oldSeen++;
                }
                if (kind[emitted] == ' ' || kind[emitted] == '+') {
                    newSeen++;
                }
                emitted++;
            }

            int oldCount = 0;
            int newCount = 0;
            for (int index = start; index < end; index++) {
                if (kind[index] == ' ' || kind[index] == '-') {
                    oldCount++;
                }
                if (kind[index] == ' ' || kind[index] == '+') {
                    newCount++;
                }
            }
            int oldStart = oldCount == 0 ? oldSeen : oldSeen + 1;
            int newStart = newCount == 0 ? newSeen : newSeen + 1;
            writer.append("@@ -" + oldStart + "," + oldCount + " +" + newStart + "," + newCount + " @@");
            for (int index = start; index < end; index++) {
                writer.append(kind[index] + line[index]);
            }

            while (emitted < end) {
                if (kind[emitted] == ' ' || kind[emitted] == '-') {
                    oldSeen++;
                }
                if (kind[emitted] == ' ' || kind[emitted] == '+') {
                    newSeen++;
                }
                emitted++;
            }
            groupStart = groupEnd + 1;
        }

        return new DiffResult(writer.text(), added, removed, writer.isTruncated());
    }

    /** Bounded text collector; every line is capped and the total is capped. */
    private static final class HunkWriter {

        private final StringBuilder text;
        private boolean truncated;

        private HunkWriter() {
            this.text = new StringBuilder();
            this.truncated = false;
        }

        private void append(String value) {
            if (this.truncated) {
                return;
            }
            if (this.text.length() >= MAX_OUTPUT_CHARS) {
                this.truncated = true;
                return;
            }
            String bounded = value;
            if (bounded.length() > MAX_LINE_CHARS) {
                bounded = bounded.substring(0, MAX_LINE_CHARS) + "...";
                this.truncated = true;
            }
            this.text.append(bounded).append('\n');
        }

        private String text() {
            return this.text.toString();
        }

        private boolean isTruncated() {
            return this.truncated;
        }
    }

    /** Unified diff output plus change counters. */
    private static final class DiffResult {

        private final String text;
        private final int added;
        private final int removed;
        private final boolean truncated;

        private DiffResult(String textValue, int addedValue, int removedValue, boolean truncatedValue) {
            this.text = textValue;
            this.added = addedValue;
            this.removed = removedValue;
            this.truncated = truncatedValue;
        }

        private String getText() {
            return this.text;
        }

        private int getAdded() {
            return this.added;
        }

        private int getRemoved() {
            return this.removed;
        }

        private boolean isTruncated() {
            return this.truncated;
        }
    }
}
