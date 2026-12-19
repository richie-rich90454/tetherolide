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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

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
            String body = join(code);
            // Single-line snippets stay plain so tiny examples keep one readable Text node.
            if (body.indexOf('\n') >= 0 && isHighlightable(language)) {
                List<CodeToken> tokens = highlight(language, body);
                for (int tokenIndex = 0; tokenIndex < tokens.size(); tokenIndex++) {
                    CodeToken token = tokens.get(tokenIndex);
                    addText(block, budget, token.getText(), token.getStyle());
                }
            } else {
                addText(block, budget, body, null);
            }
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
            // why: the render budget is exhausted.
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
            String color = tokenColor(style);
            if (color != null) {
                // The shared stylesheet has no token rules, so the span carries its own fill.
                text.setStyle("-fx-fill: " + color + ";");
            }
        }
        flow.getChildren().add(text);
    }

    private static String tokenColor(String style) {
        if ("md-code-keyword".equals(style)) {
            return "#e06c75";
        }
        if ("md-code-string".equals(style)) {
            return "#98c379";
        }
        if ("md-code-comment".equals(style)) {
            return "#7f848e";
        }
        if ("md-code-number".equals(style)) {
            return "#d19a66";
        }
        // why: the style has no token color.
        return null;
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

    /** One styled span of a highlighted code block. */
    static final class CodeToken {

        private final String text;
        private final String style;

        CodeToken(String textValue, String styleValue) {
            this.text = textValue;
            this.style = styleValue;
        }

        String getText() {
            return this.text;
        }

        String getStyle() {
            return this.style;
        }
    }

    static final int MAX_HIGHLIGHT_TOKENS = 120;

    private static final int CODE_NONE = 0;
    private static final int CODE_JAVA = 1;
    private static final int CODE_JSON = 2;
    private static final int CODE_SQL = 3;
    private static final int CODE_SHELL = 4;

    private static final String STYLE_KEYWORD = "md-code-keyword";
    private static final String STYLE_STRING = "md-code-string";
    private static final String STYLE_COMMENT = "md-code-comment";
    private static final String STYLE_NUMBER = "md-code-number";

    private static final HashSet<String> JAVA_KEYWORDS = keywordSet(new String[] {
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char",
        "class", "const", "continue", "default", "do", "double", "else", "enum",
        "extends", "final", "finally", "float", "for", "goto", "if", "implements",
        "import", "instanceof", "int", "interface", "long", "native", "new",
        "package", "private", "protected", "public", "return", "short", "static",
        "strictfp", "super", "switch", "synchronized", "this", "throw", "throws",
        "transient", "try", "void", "volatile", "while", "true", "false", "null"
    });

    private static final HashSet<String> JSON_KEYWORDS = keywordSet(new String[] {
        "true", "false", "null"
    });

    private static final HashSet<String> SQL_KEYWORDS = keywordSet(new String[] {
        "select", "from", "where", "insert", "into", "values", "update", "set",
        "delete", "create", "table", "drop", "alter", "add", "index", "join",
        "left", "right", "inner", "outer", "on", "group", "by", "order", "having",
        "limit", "offset", "as", "and", "or", "not", "null", "is", "in", "like",
        "between", "distinct", "union", "all", "count", "sum", "avg", "min", "max",
        "primary", "key", "foreign", "references", "default"
    });

    private static final HashSet<String> SHELL_KEYWORDS = keywordSet(new String[] {
        "if", "then", "else", "elif", "fi", "for", "while", "do", "done", "case",
        "esac", "function", "in", "echo", "export", "local", "return", "exit",
        "cd", "source", "set", "unset", "read", "shift"
    });

    private static HashSet<String> keywordSet(String[] values) {
        HashSet<String> set = new HashSet<String>();
        for (int index = 0; index < values.length; index++) {
            set.add(values[index]);
        }
        return set;
    }

    static boolean isHighlightable(String language) {
        return codeKind(language) != CODE_NONE;
    }

    private static int codeKind(String language) {
        if (language == null) {
            return CODE_NONE;
        }
        String lower = language.toLowerCase(Locale.ROOT);
        if ("java".equals(lower)) {
            return CODE_JAVA;
        }
        if ("json".equals(lower)) {
            return CODE_JSON;
        }
        if ("sql".equals(lower)) {
            return CODE_SQL;
        }
        if ("sh".equals(lower) || "bash".equals(lower)
                || "shell".equals(lower) || "zsh".equals(lower)) {
            return CODE_SHELL;
        }
        return CODE_NONE;
    }

    /**
     * Splits code into at most {@link #MAX_HIGHLIGHT_TOKENS} styled spans. The
     * concatenation of every token always equals the input, so nothing is lost.
     */
    static List<CodeToken> highlight(String language, String code) {
        ArrayList<CodeToken> tokens = new ArrayList<CodeToken>();
        String source = code == null ? "" : code;
        int kind = codeKind(language);
        if (source.length() == 0) {
            return tokens;
        }
        if (kind == CODE_NONE) {
            addToken(tokens, source, null);
            return tokens;
        }
        StringBuilder plain = new StringBuilder();
        int index = 0;
        int length = source.length();
        while (index < length) {
            if (tokens.size() >= MAX_HIGHLIGHT_TOKENS - 1) {
                break;
            }
            int next = highlightAt(tokens, plain, source, index, kind);
            if (next == index) {
                plain.append(source.charAt(index));
                index++;
            } else {
                index = next;
            }
        }
        flushPlain(tokens, plain);
        if (index < length) {
            addToken(tokens, source.substring(index), null);
        }
        return tokens;
    }

    /** Highlights one token at {@code index}, returning the next index or the same one. */
    private static int highlightAt(ArrayList<CodeToken> tokens, StringBuilder plain, String source,
            int index, int kind) {
        int length = source.length();
        char current = source.charAt(index);
        if (supportsBlockComment(kind) && current == '/'
                && index + 1 < length && source.charAt(index + 1) == '*') {
            flushPlain(tokens, plain);
            int closing = source.indexOf("*/", index + 2);
            int stop = closing < 0 ? length : closing + 2;
            addToken(tokens, source.substring(index, stop), STYLE_COMMENT);
            return stop;
        }
        if (isLineComment(kind, source, index)) {
            flushPlain(tokens, plain);
            int newline = source.indexOf('\n', index);
            int stop = newline < 0 ? length : newline;
            addToken(tokens, source.substring(index, stop), STYLE_COMMENT);
            return stop;
        }
        if (isQuote(kind, current)) {
            flushPlain(tokens, plain);
            int stop = scanString(source, index, current);
            addToken(tokens, source.substring(index, stop), STYLE_STRING);
            return stop;
        }
        if (Character.isDigit(current) && startsNumber(source, index)) {
            flushPlain(tokens, plain);
            int stop = scanNumber(source, index);
            addToken(tokens, source.substring(index, stop), STYLE_NUMBER);
            return stop;
        }
        if (isWordStart(current)) {
            int stop = index + 1;
            while (stop < length && isWordPart(source.charAt(stop))) {
                stop++;
            }
            String word = source.substring(index, stop);
            if (isKeyword(kind, word)) {
                flushPlain(tokens, plain);
                addToken(tokens, word, STYLE_KEYWORD);
            } else {
                plain.append(word);
            }
            return stop;
        }
        return index;
    }

    private static void addToken(ArrayList<CodeToken> tokens, String text, String style) {
        if (text == null || text.length() == 0) {
            return;
        }
        if (tokens.size() > 0) {
            CodeToken last = tokens.get(tokens.size() - 1);
            boolean sameStyle = last.getStyle() == null
                ? style == null : last.getStyle().equals(style);
            if (sameStyle || tokens.size() >= MAX_HIGHLIGHT_TOKENS) {
                tokens.set(tokens.size() - 1,
                    new CodeToken(last.getText() + text, last.getStyle()));
                return;
            }
        }
        tokens.add(new CodeToken(text, style));
    }

    private static void flushPlain(ArrayList<CodeToken> tokens, StringBuilder plain) {
        if (plain.length() > 0) {
            addToken(tokens, plain.toString(), null);
            plain.setLength(0);
        }
    }

    private static boolean supportsBlockComment(int kind) {
        return kind == CODE_JAVA || kind == CODE_SQL;
    }

    private static boolean isLineComment(int kind, String source, int index) {
        char current = source.charAt(index);
        boolean hasNext = index + 1 < source.length();
        if (kind == CODE_JAVA) {
            return current == '/' && hasNext && source.charAt(index + 1) == '/';
        }
        if (kind == CODE_SQL) {
            return current == '-' && hasNext && source.charAt(index + 1) == '-';
        }
        if (kind == CODE_SHELL) {
            // A hash only starts a comment at the beginning of a word.
            boolean wordStart = index == 0
                || Character.isWhitespace(source.charAt(index - 1));
            return current == '#' && wordStart;
        }
        return false;
    }

    private static boolean isQuote(int kind, char value) {
        if (kind == CODE_JAVA || kind == CODE_SHELL) {
            return value == '"' || value == '\'';
        }
        if (kind == CODE_JSON) {
            return value == '"';
        }
        if (kind == CODE_SQL) {
            return value == '\'';
        }
        return false;
    }

    private static int scanString(String source, int start, char quote) {
        int index = start + 1;
        while (index < source.length()) {
            char current = source.charAt(index);
            if (current == '\\' && index + 1 < source.length()) {
                index += 2;
                continue;
            }
            if (current == quote) {
                if (quote == '\'' && index + 1 < source.length()
                        && source.charAt(index + 1) == quote) {
                    index += 2;
                    continue;
                }
                return index + 1;
            }
            if (current == '\n') {
                return index;
            }
            index++;
        }
        return source.length();
    }

    private static boolean startsNumber(String source, int index) {
        return index == 0 || !isWordPart(source.charAt(index - 1));
    }

    private static int scanNumber(String source, int start) {
        if (isHexPrefix(source, start)) {
            return scanHexDigits(source, start + 2);
        }
        int index = scanDecimalDigits(source, start);
        return scanExponent(source, index);
    }

    private static boolean isHexPrefix(String source, int index) {
        return source.charAt(index) == '0' && index + 1 < source.length()
            && (source.charAt(index + 1) == 'x' || source.charAt(index + 1) == 'X');
    }

    private static int scanHexDigits(String source, int index) {
        int end = index;
        while (end < source.length() && isHexDigit(source.charAt(end))) {
            end++;
        }
        return end;
    }

    private static int scanDecimalDigits(String source, int start) {
        int index = start;
        while (index < source.length()) {
            char current = source.charAt(index);
            if (Character.isDigit(current) || current == '.' || current == '_') {
                index++;
            } else {
                break;
            }
        }
        return index;
    }

    private static int scanExponent(String source, int index) {
        if (index >= source.length()
                || (source.charAt(index) != 'e' && source.charAt(index) != 'E')) {
            return index;
        }
        int exponent = skipExponentSign(source, index + 1);
        if (exponent < source.length() && Character.isDigit(source.charAt(exponent))) {
            return scanDigits(source, exponent + 1);
        }
        return index;
    }

    private static int skipExponentSign(String source, int index) {
        if (index < source.length()
                && (source.charAt(index) == '+' || source.charAt(index) == '-')) {
            return index + 1;
        }
        return index;
    }

    private static int scanDigits(String source, int index) {
        int end = index;
        while (end < source.length() && Character.isDigit(source.charAt(end))) {
            end++;
        }
        return end;
    }

    private static boolean isHexDigit(char value) {
        return Character.isDigit(value)
            || (value >= 'a' && value <= 'f') || (value >= 'A' && value <= 'F');
    }

    private static boolean isKeyword(int kind, String word) {
        if (kind == CODE_JAVA) {
            return JAVA_KEYWORDS.contains(word);
        }
        if (kind == CODE_JSON) {
            return JSON_KEYWORDS.contains(word);
        }
        if (kind == CODE_SQL) {
            return SQL_KEYWORDS.contains(word.toLowerCase(Locale.ROOT));
        }
        if (kind == CODE_SHELL) {
            return SHELL_KEYWORDS.contains(word);
        }
        return false;
    }

    private static boolean isWordStart(char value) {
        return Character.isLetter(value) || value == '_';
    }

    private static boolean isWordPart(char value) {
        return Character.isLetterOrDigit(value) || value == '_';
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
