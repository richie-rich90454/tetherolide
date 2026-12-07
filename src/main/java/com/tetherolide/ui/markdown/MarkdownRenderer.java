package com.tetherolide.ui.markdown;

import javafx.event.EventHandler;
import javafx.scene.Cursor;
import javafx.scene.Parent;
import javafx.scene.control.TextArea;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import java.util.ArrayList;

/** Dependency-free Markdown renderer backed by JavaFX TextFlow nodes. */
public final class MarkdownRenderer {

    public static final int MAX_CHARACTERS = 4000;
    public static final int MAX_NODES = 400;
    public static final String TRUNCATION_MARKER = "[Truncated]";

    private static final String FENCE = "```";
    private static final int EXPANDED_ROWS = 14;
    private static final double EXPANDED_HEIGHT = 320;

    private MarkdownRenderer() {
    }

    /** Renders Markdown into a fresh VBox of block nodes. */
    public static Parent render(String markdown) {
        VBox root = new VBox();
        appendInto(root, markdown);
        return root;
    }

    /** Replaces the children of an existing VBox with rendered Markdown blocks. */
    public static void into(VBox container, String markdown) {
        if (container == null) {
            return;
        }
        container.getChildren().clear();
        appendInto(container, markdown);
    }

    /** True when the source exceeds the character budget and needs expansion. */
    public static boolean isTruncated(String markdown) {
        return normalize(markdown).length() > MAX_CHARACTERS;
    }

    /** The portion hidden behind the character budget; empty when nothing is hidden. */
    public static String remainder(String markdown) {
        String full = normalize(markdown);
        if (full.length() <= MAX_CHARACTERS) {
            return "";
        }
        return full.substring(MAX_CHARACTERS);
    }

    private static void appendInto(VBox root, String markdown) {
        NodeBudget budget = new NodeBudget(MAX_NODES);
        budget.take();
        String full = normalize(markdown);
        boolean truncated = full.length() > MAX_CHARACTERS;
        String source = truncated ? full.substring(0, MAX_CHARACTERS) : full;
        String[] lines = splitLines(source);
        int index = 0;
        while (index < lines.length) {
            String trimmed = lines[index].trim();
            if (trimmed.length() == 0) {
                index++;
            } else if (trimmed.startsWith(FENCE)) {
                index = appendCodeBlock(root, budget, lines, index, trimmed);
            } else if (isRule(trimmed)) {
                appendRule(root, budget);
                index++;
            } else if (isHeading(trimmed)) {
                appendHeading(root, budget, trimmed);
                index++;
            } else if (trimmed.charAt(0) == '>') {
                index = appendQuote(root, budget, lines, index);
            } else if (markerLength(trimmed) > 0) {
                index = appendList(root, budget, lines, index);
            } else {
                index = appendParagraph(root, budget, lines, index);
            }
        }
        if (truncated) {
            appendExpansion(root, full);
        } else if (budget.isExhausted()) {
            appendMarker(root, budget, full);
        }
    }

    // The toggle is plain Text so rendering never constructs a JavaFX control; the
    // read-only area is created only when the reader asks for it.
    private static void appendExpansion(VBox root, String full) {
        TextFlow row = new TextFlow();
        row.getStyleClass().add("md-expand-row");
        Text marker = new Text(TRUNCATION_MARKER);
        marker.getStyleClass().add("md-text");
        Text toggle = new Text(" Show full answer");
        toggle.getStyleClass().add("md-text");
        toggle.getStyleClass().add("md-expand");
        toggle.setCursor(Cursor.HAND);
        toggle.setOnMouseClicked(new ExpansionHandler(root, toggle,
            full.substring(MAX_CHARACTERS)));
        row.getChildren().add(marker);
        row.getChildren().add(toggle);
        root.getChildren().add(row);
    }

    private static final class ExpansionHandler implements EventHandler<MouseEvent> {
        private final VBox root;
        private final Text toggle;
        private final String hidden;
        private TextArea area;

        ExpansionHandler(VBox rootValue, Text toggleValue, String hiddenValue) {
            this.root = rootValue;
            this.toggle = toggleValue;
            this.hidden = hiddenValue;
        }

        public void handle(MouseEvent event) {
            if (this.area == null) {
                TextArea expanded = new TextArea(this.hidden);
                expanded.setEditable(false);
                expanded.setWrapText(true);
                expanded.setPrefRowCount(EXPANDED_ROWS);
                expanded.setMaxHeight(EXPANDED_HEIGHT);
                expanded.getStyleClass().add("md-expanded");
                this.root.getChildren().add(expanded);
                this.area = expanded;
                this.toggle.setText(" Hide full answer");
            } else {
                this.root.getChildren().remove(this.area);
                this.area = null;
                this.toggle.setText(" Show full answer");
            }
        }
    }

    private static void appendHeading(VBox root, NodeBudget budget, String trimmed) {
        int level = headingLevel(trimmed);
        String content = trimmed.substring(level).trim();
        int end = content.length();
        while (end > 0 && content.charAt(end - 1) == '#') {
            end--;
        }
        if (end > 0 && end < content.length() && content.charAt(end - 1) == ' ') {
            content = content.substring(0, end).trim();
        }
        TextFlow flow = createFlow(budget, "md-heading-" + level);
        if (flow != null) {
            new InlineTextBuilder(budget, flow).append(content);
            attach(root, flow);
        }
    }

    private static int appendCodeBlock(VBox root, NodeBudget budget,
                                       String[] lines, int index, String opening) {
        String language = opening.length() > FENCE.length()
            ? opening.substring(FENCE.length()).trim() : "";
        ArrayList<String> code = new ArrayList<String>();
        int cursor = index + 1;
        while (cursor < lines.length && !lines[cursor].trim().startsWith(FENCE)) {
            code.add(lines[cursor]);
            cursor++;
        }
        if (cursor < lines.length) {
            cursor++;
        }
        TextFlow block = createFlow(budget, "md-code-block");
        if (block != null) {
            if (language.length() > 0) {
                addText(block, budget, language, "md-code-lang");
                addText(block, budget, "\n", null);
            }
            addText(block, budget, join(code), null);
            attach(root, block);
        }
        return cursor;
    }

    private static void appendRule(VBox root, NodeBudget budget) {
        if (!budget.take()) {
            return;
        }
        Region rule = new Region();
        rule.getStyleClass().add("md-rule");
        rule.setPrefHeight(1);
        rule.setMaxHeight(1);
        root.getChildren().add(rule);
    }

    private static int appendQuote(VBox root, NodeBudget budget,
                                   String[] lines, int index) {
        ArrayList<String> parts = new ArrayList<String>();
        int cursor = index;
        while (cursor < lines.length) {
            String trimmed = lines[cursor].trim();
            if (!trimmed.startsWith(">")) {
                break;
            }
            String content = trimmed.substring(1);
            if (content.startsWith(" ")) {
                content = content.substring(1);
            }
            parts.add(content);
            cursor++;
        }
        TextFlow flow = createFlow(budget, "md-quote");
        if (flow != null) {
            new InlineTextBuilder(budget, flow).append(join(parts));
            attach(root, flow);
        }
        return cursor;
    }

    private static int appendList(VBox root, NodeBudget budget,
                                  String[] lines, int index) {
        boolean ordered = Character.isDigit(lines[index].trim().charAt(0));
        ArrayList<String> items = new ArrayList<String>();
        int cursor = index;
        while (cursor < lines.length) {
            String trimmed = lines[cursor].trim();
            int length = markerLength(trimmed);
            if (length <= 0 || Character.isDigit(trimmed.charAt(0)) != ordered) {
                break;
            }
            if (ordered) {
                items.add(trimmed.substring(0, length));
            } else {
                items.add("\u2022 ");
            }
            items.add(trimmed.substring(length));
            cursor++;
        }
        if (!budget.take()) {
            return cursor;
        }
        VBox list = new VBox(4);
        list.getStyleClass().add("md-list");
        for (int position = 0; position < items.size(); position += 2) {
            TextFlow item = createFlow(budget, null);
            if (item == null) {
                break;
            }
            if (budget.take()) {
                Text marker = new Text(items.get(position));
                marker.getStyleClass().add("md-text");
                item.getChildren().add(marker);
            }
            new InlineTextBuilder(budget, item).append(items.get(position + 1));
            if (!item.getChildren().isEmpty()) {
                list.getChildren().add(item);
            }
        }
        if (!list.getChildren().isEmpty()) {
            root.getChildren().add(list);
        }
        return cursor;
    }

    private static int appendParagraph(VBox root, NodeBudget budget,
                                       String[] lines, int index) {
        ArrayList<String> parts = new ArrayList<String>();
        int cursor = index;
        while (cursor < lines.length) {
            String trimmed = lines[cursor].trim();
            if (trimmed.length() == 0 || startsBlock(trimmed)) {
                break;
            }
            parts.add(trimmed);
            cursor++;
        }
        TextFlow flow = createFlow(budget, "md-paragraph");
        if (flow != null) {
            new InlineTextBuilder(budget, flow).append(join(parts));
            attach(root, flow);
        }
        return cursor;
    }

    private static TextFlow createFlow(NodeBudget budget, String style) {
        if (!budget.take()) {
            return null;
        }
        TextFlow flow = new TextFlow();
        if (style != null) {
            flow.getStyleClass().add(style);
        }
        return flow;
    }

    private static void attach(VBox root, TextFlow flow) {
        if (!flow.getChildren().isEmpty()) {
            root.getChildren().add(flow);
        }
    }

    private static void addText(TextFlow flow, NodeBudget budget,
                                String value, String style) {
        if (!budget.take()) {
            return;
        }
        Text text = new Text(value);
        text.getStyleClass().add("md-text");
        if (style != null) {
            text.getStyleClass().add(style);
        }
        flow.getChildren().add(text);
    }

    private static void appendMarker(VBox root, NodeBudget budget, String full) {
        if (!budget.takeMarker()) {
            return;
        }
        Text marker = new Text(TRUNCATION_MARKER);
        marker.getStyleClass().add("md-text");
        marker.getStyleClass().add("md-expand");
        marker.setCursor(Cursor.HAND);
        marker.setAccessibleText("Show full answer");
        marker.setOnMouseClicked(new MarkerExpansionHandler(root, full));
        root.getChildren().add(marker);
    }

    private static final class MarkerExpansionHandler implements EventHandler<MouseEvent> {
        private final VBox root;
        private final String source;
        private TextArea area;

        MarkerExpansionHandler(VBox rootValue, String sourceValue) {
            this.root = rootValue;
            this.source = sourceValue;
        }

        public void handle(MouseEvent event) {
            if (this.area == null) {
                TextArea expanded = new TextArea(this.source);
                expanded.setEditable(false);
                expanded.setWrapText(true);
                expanded.setPrefRowCount(EXPANDED_ROWS);
                expanded.setMaxHeight(EXPANDED_HEIGHT);
                expanded.getStyleClass().add("md-expanded");
                this.root.getChildren().add(expanded);
                this.area = expanded;
            } else {
                this.root.getChildren().remove(this.area);
                this.area = null;
            }
        }
    }

    private static String join(ArrayList<String> lines) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < lines.size(); index++) {
            if (index > 0) {
                builder.append('\n');
            }
            builder.append(lines.get(index));
        }
        return builder.toString();
    }

    private static String normalize(String markdown) {
        if (markdown == null) {
            return "";
        }
        return markdown.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static String[] splitLines(String source) {
        return source.split("\n", -1);
    }

    private static boolean startsBlock(String trimmed) {
        return trimmed.startsWith(FENCE) || isRule(trimmed) || isHeading(trimmed)
            || trimmed.charAt(0) == '>' || markerLength(trimmed) > 0;
    }

    private static boolean isHeading(String trimmed) {
        if (trimmed.length() == 0 || trimmed.charAt(0) != '#') {
            return false;
        }
        int level = headingLevel(trimmed);
        return level >= 1 && level <= 6
            && (level == trimmed.length() || trimmed.charAt(level) == ' ');
    }

    private static int headingLevel(String trimmed) {
        int level = 0;
        while (level < trimmed.length() && trimmed.charAt(level) == '#') {
            level++;
        }
        return level;
    }

    private static boolean isRule(String trimmed) {
        if (trimmed.length() < 3) {
            return false;
        }
        char marker = trimmed.charAt(0);
        if (marker != '-' && marker != '*' && marker != '_') {
            return false;
        }
        for (int index = 1; index < trimmed.length(); index++) {
            if (trimmed.charAt(index) != marker) {
                return false;
            }
        }
        return true;
    }

    private static int markerLength(String trimmed) {
        if (trimmed.length() >= 2
                && (trimmed.charAt(0) == '-' || trimmed.charAt(0) == '*'
                    || trimmed.charAt(0) == '+')
                && trimmed.charAt(1) == ' ') {
            return 2;
        }
        if (trimmed.length() > 0 && Character.isDigit(trimmed.charAt(0))) {
            int index = 0;
            while (index < trimmed.length() && Character.isDigit(trimmed.charAt(index))) {
                index++;
            }
            if (index + 1 < trimmed.length()
                    && (trimmed.charAt(index) == '.' || trimmed.charAt(index) == ')')
                    && trimmed.charAt(index + 1) == ' ') {
                return index + 2;
            }
        }
        return -1;
    }
}
