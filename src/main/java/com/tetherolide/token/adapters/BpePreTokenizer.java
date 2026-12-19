package com.tetherolide.token.adapters;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pre-tokenization reproduced from a tokenizer.json pre_tokenizer block.
 *
 * <p>Supported exactly: no pre-tokenizer, Whitespace, BertPreTokenizer,
 * Punctuation, Metaspace and ByteLevel (GPT-2 regex, executable by java.util.regex).
 * A Sequence of supported stages is supported. Anything else, such as a custom
 * Split regex, degrades to the documented fallback below and reports inexact.</p>
 *
 * <p>Fallback: whitespace is dropped and runs of punctuation are isolated,
 * matching the common Bert-style split. Counts produced through it are marked
 * estimated, never exact.</p>
 */
public class BpePreTokenizer {

    public static final String STAGE_IDENTITY = "identity";
    public static final String STAGE_WHITESPACE = "whitespace";
    public static final String STAGE_PUNCTUATION = "punctuation";
    public static final String STAGE_BERT = "bert";
    public static final String STAGE_METASPACE = "metaspace";
    public static final String STAGE_BYTE_LEVEL = "byteLevel";
    public static final String STAGE_BYTE_LEVEL_PLAIN = "byteLevelPlain";

    private static final Pattern WHITESPACE_PATTERN =
        Pattern.compile("\\w+|[^\\w\\s]+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern BYTE_LEVEL_PATTERN = Pattern.compile(
        "'s|'t|'re|'ve|'m|'ll|'d| ?\\p{L}+| ?\\p{N}+| ?[^\\s\\p{L}\\p{N}]+|\\s+(?!\\S)|\\s+",
        Pattern.UNICODE_CHARACTER_CLASS);
    private static final String METASPACE_MARKER = "\u2581";
    private static final String[] BYTE_TO_UNICODE = buildByteToUnicode();
    private static final int EXACT = 1;
    private static final int METASPACE_PREPEND = 2;

    private final List<String> stages;
    private final int flags;

    private BpePreTokenizer(List<String> stages, int flags) {
        this.stages = new ArrayList<String>(stages);
        this.flags = flags;
    }

    public static BpePreTokenizer identity() {
        return new BpePreTokenizer(new ArrayList<String>(), EXACT);
    }

    public static BpePreTokenizer approximate() {
        ArrayList<String> stages = new ArrayList<String>();
        stages.add(STAGE_BERT);
        return new BpePreTokenizer(stages, 0);
    }

    public static BpePreTokenizer single(String stage) {
        ArrayList<String> stages = new ArrayList<String>();
        stages.add(stage);
        return new BpePreTokenizer(stages, EXACT);
    }

    /** Builds an exact tokenizer from a sequence of stages. */
    public static BpePreTokenizer sequence(List<String> stages) {
        return new BpePreTokenizer(stages, EXACT);
    }

    /** Returns a copy that reports its counts as estimated. */
    public BpePreTokenizer inexact() {
        return new BpePreTokenizer(this.stages, this.flags & ~EXACT);
    }

    /** Returns a copy that prepends the metaspace marker. */
    public BpePreTokenizer withMetaspacePrepend() {
        return new BpePreTokenizer(this.stages, this.flags | METASPACE_PREPEND);
    }

    public boolean isExact() {
        return (this.flags & EXACT) != 0;
    }

    public boolean isByteLevel() {
        return stages.contains(STAGE_BYTE_LEVEL) || stages.contains(STAGE_BYTE_LEVEL_PLAIN);
    }

    public boolean isMetaspacePrepend() {
        return (this.flags & METASPACE_PREPEND) != 0;
    }

    public List<String> getStages() {
        return new ArrayList<String>(stages);
    }

    public List<String> split(String text) {
        List<String> chunks = new ArrayList<String>();
        chunks.add(text);
        for (int index = 0; index < stages.size(); index++) {
            chunks = applyStage(stages.get(index), chunks);
        }
        return chunks;
    }

    private List<String> applyStage(String stage, List<String> chunks) {
        ArrayList<String> result = new ArrayList<String>();
        for (int index = 0; index < chunks.size(); index++) {
            String chunk = chunks.get(index);
            if (STAGE_IDENTITY.equals(stage)) {
                result.add(chunk);
            } else if (STAGE_WHITESPACE.equals(stage)) {
                splitWhitespace(chunk, result);
            } else if (STAGE_PUNCTUATION.equals(stage)) {
                splitPunctuation(chunk, result);
            } else if (STAGE_BERT.equals(stage)) {
                splitBert(chunk, result);
            } else if (STAGE_METASPACE.equals(stage)) {
                splitMetaspace(chunk, result);
            } else if (STAGE_BYTE_LEVEL.equals(stage)) {
                splitByteLevel(chunk, result, true);
            } else if (STAGE_BYTE_LEVEL_PLAIN.equals(stage)) {
                splitByteLevel(chunk, result, false);
            } else {
                result.add(chunk);
            }
        }
        return result;
    }

    private void splitWhitespace(String chunk, List<String> result) {
        Matcher matcher = WHITESPACE_PATTERN.matcher(chunk);
        while (matcher.find()) {
            result.add(matcher.group());
        }
    }

    private void splitBert(String chunk, List<String> result) {
        int index = 0;
        StringBuilder word = new StringBuilder();
        while (index < chunk.length()) {
            int codePoint = chunk.codePointAt(index);
            int width = Character.charCount(codePoint);
            if (Character.isWhitespace(codePoint)) {
                flush(word, result);
            } else if (isPunctuation(codePoint)) {
                flush(word, result);
                result.add(chunk.substring(index, index + width));
            } else {
                word.appendCodePoint(codePoint);
            }
            index += width;
        }
        flush(word, result);
    }

    private void splitPunctuation(String chunk, List<String> result) {
        int index = 0;
        StringBuilder run = new StringBuilder();
        while (index < chunk.length()) {
            int codePoint = chunk.codePointAt(index);
            int width = Character.charCount(codePoint);
            if (isPunctuation(codePoint)) {
                flush(run, result);
                result.add(chunk.substring(index, index + width));
            } else {
                run.appendCodePoint(codePoint);
            }
            index += width;
        }
        flush(run, result);
    }

    private void splitMetaspace(String chunk, List<String> result) {
        if (chunk.length() == 0) {
            return;
        }
        StringBuilder prepared = new StringBuilder();
        if (this.isMetaspacePrepend() && chunk.charAt(0) != METASPACE_MARKER.charAt(0)) {
            prepared.append(METASPACE_MARKER);
        }
        for (int index = 0; index < chunk.length(); index++) {
            char current = chunk.charAt(index);
            if (current == ' ') {
                prepared.append(METASPACE_MARKER);
            } else {
                prepared.append(current);
            }
        }
        String text = prepared.toString();
        int start = 0;
        for (int index = 1; index < text.length(); index++) {
            if (text.charAt(index) == METASPACE_MARKER.charAt(0)) {
                result.add(text.substring(start, index));
                start = index;
            }
        }
        result.add(text.substring(start));
    }

    private void splitByteLevel(String chunk, List<String> result, boolean useRegex) {
        String mapped = mapBytesToUnicode(chunk);
        if (!useRegex) {
            result.add(mapped);
            return;
        }
        Matcher matcher = BYTE_LEVEL_PATTERN.matcher(mapped);
        while (matcher.find()) {
            result.add(matcher.group());
        }
    }

    private static String mapBytesToUnicode(String chunk) {
        byte[] bytes = chunk.getBytes(StandardCharsets.UTF_8);
        StringBuilder mapped = new StringBuilder(bytes.length);
        for (int index = 0; index < bytes.length; index++) {
            mapped.append(BYTE_TO_UNICODE[bytes[index] & 0xFF]);
        }
        return mapped.toString();
    }

    private static String[] buildByteToUnicode() {
        String[] table = new String[256];
        int extra = 0;
        for (int value = 0; value < 256; value++) {
            boolean printable = (value >= 33 && value <= 126)
                || (value >= 161 && value <= 172)
                || (value >= 174 && value <= 255);
            if (printable) {
                table[value] = String.valueOf((char) value);
            }
        }
        for (int value = 0; value < 256; value++) {
            if (table[value] == null) {
                table[value] = String.valueOf((char) (256 + extra));
                extra++;
            }
        }
        return table;
    }

    private static boolean isPunctuation(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.CONNECTOR_PUNCTUATION
            || type == Character.DASH_PUNCTUATION
            || type == Character.START_PUNCTUATION
            || type == Character.END_PUNCTUATION
            || type == Character.INITIAL_QUOTE_PUNCTUATION
            || type == Character.FINAL_QUOTE_PUNCTUATION
            || type == Character.OTHER_PUNCTUATION;
    }

    private static void flush(StringBuilder word, List<String> result) {
        if (word.length() > 0) {
            result.add(word.toString());
            word.setLength(0);
        }
    }
}
