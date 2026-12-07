package com.tetherolide.context;

import java.util.List;
import java.util.Locale;

/**
 * A bounded, provenance-tagged envelope for text the application did not author:
 * tool output, retrieved documents, file contents and web or MCP results.
 *
 * <p>The envelope gives the model an explicit boundary between instructions and
 * data. It is a mitigation, not a security boundary: it never grants permissions,
 * executes tools or changes policy based on the enclosed text, and a model can
 * still be persuaded by content inside it. Callers must keep treating the closed
 * text as data.</p>
 *
 * <p>Content is size-bounded with a visible elision marker. Any text that tries to
 * forge the envelope markers is neutralized first, so the body cannot close the
 * block early. Source and trust values are sanitized to one header-safe token.</p>
 */
public final class UntrustedContent {

    /** Trust label for text the application authored. Such text is normally not wrapped. */
    public static final String TRUSTED = "trusted";
    /** Trust label for tool output, documents, files, web and MCP results. */
    public static final String UNTRUSTED = "untrusted";

    /** Default character cap for one wrapped block. */
    public static final int DEFAULT_MAX_CHARS = 8000;

    private static final String OPEN_MARKER = "<<<UNTRUSTED-CONTENT";
    private static final String CLOSE_MARKER = "END-UNTRUSTED-CONTENT>>>";
    private static final String NEUTRALIZED_OPEN = "[neutralized open marker]";
    private static final String NEUTRALIZED_CLOSE = "[neutralized close marker]";
    private static final int MAX_SOURCE_CHARS = 80;

    private final String content;
    private final String source;
    private final String trust;
    private final int originalLength;
    private final int maxChars;
    private final String body;
    private final boolean elided;

    public UntrustedContent(String contentValue, String sourceValue) {
        this(contentValue, sourceValue, UNTRUSTED, DEFAULT_MAX_CHARS);
    }

    public UntrustedContent(String contentValue, String sourceValue, String trustValue,
                            int maxCharsValue) {
        this.content = contentValue == null ? "" : contentValue;
        this.source = sanitizeSource(sourceValue);
        this.trust = sanitizeSource(trustValue);
        this.originalLength = this.content.length();
        this.maxChars = maxCharsValue <= 0 ? DEFAULT_MAX_CHARS : maxCharsValue;
        String neutralized = neutralize(this.content);
        String bounded = bound(neutralized, this.maxChars);
        this.body = bounded;
        this.elided = bounded.length() < neutralized.length();
    }

    /** Raw, unwrapped content exactly as supplied. */
    public String getContent() {
        return this.content;
    }

    /** One-line provenance source, for example {@code tool-output} or {@code file:src/Main.java}. */
    public String getSource() {
        return this.source;
    }

    public String getTrust() {
        return this.trust;
    }

    public int getOriginalLength() {
        return this.originalLength;
    }

    public int getMaxChars() {
        return this.maxChars;
    }

    /** True when the body was shortened to fit the character cap. */
    public boolean isElided() {
        return this.elided;
    }

    /** The bounded body without the envelope markers. */
    public String getBody() {
        return this.body;
    }

    /**
     * The delimited block. The first line carries source, trust and original length;
     * the body follows; a single closing marker ends the block.
     */
    public String render() {
        StringBuilder out = new StringBuilder();
        out.append(OPEN_MARKER)
            .append(" source=\"").append(this.source).append('"')
            .append(" trust=\"").append(this.trust).append('"')
            .append(" length=\"").append(this.originalLength).append('"')
            .append(">>>\n");
        out.append(this.body);
        if (this.body.length() > 0 && this.body.charAt(this.body.length() - 1) != '\n') {
            out.append('\n');
        }
        out.append("<<<").append(CLOSE_MARKER);
        return out.toString();
    }

    /** Heuristic injection warnings for this content. Mitigation only, never detection. */
    public List<String> heuristicWarnings() {
        return new InjectionHeuristic().scan(this.content);
    }

    private static String sanitizeSource(String value) {
        if (value == null || value.length() == 0) {
            return "unknown";
        }
        StringBuilder out = new StringBuilder();
        for (int index = 0; index < value.length() && out.length() < MAX_SOURCE_CHARS; index++) {
            char current = value.charAt(index);
            if (current == '"' || current == '<' || current == '>' || current == '\n'
                    || current == '\r' || Character.isISOControl(current)) {
                out.append('_');
            } else {
                out.append(current);
            }
        }
        return out.length() == 0 ? "unknown" : out.toString();
    }

    /** Replaces forged envelope markers, case-insensitively, before bounding. */
    private static String neutralize(String text) {
        String result = replaceIgnoreCase(text, OPEN_MARKER, NEUTRALIZED_OPEN);
        return replaceIgnoreCase(result, CLOSE_MARKER, NEUTRALIZED_CLOSE);
    }

    private static String replaceIgnoreCase(String text, String target, String replacement) {
        String lowerText = text.toLowerCase(Locale.ROOT);
        String lowerTarget = target.toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder();
        int start = 0;
        int found = lowerText.indexOf(lowerTarget, start);
        while (found >= 0) {
            out.append(text, start, found);
            out.append(replacement);
            start = found + target.length();
            found = lowerText.indexOf(lowerTarget, start);
        }
        out.append(text, start, text.length());
        return out.toString();
    }

    private static String bound(String text, int cap) {
        if (text.length() <= cap) {
            return text;
        }
        String counter = "[... " + text.length() + " chars elided ...]";
        if (counter.length() >= cap) {
            return counter.substring(0, cap);
        }
        int keep = cap - counter.length();
        int head = (keep + 1) / 2;
        int tail = keep - head;
        StringBuilder out = new StringBuilder();
        out.append(text, 0, head);
        out.append(counter);
        out.append(text, text.length() - tail, text.length());
        return out.toString();
    }

    /** Copies warnings into a caller-owned list without duplicates. */
    public static void addWarnings(List<String> target, List<String> found, String source) {
        if (target == null || found == null) {
            return;
        }
        for (int index = 0; index < found.size(); index++) {
            String warning = found.get(index) + " [" + source + "]";
            if (!target.contains(warning)) {
                target.add(warning);
            }
        }
    }
}
