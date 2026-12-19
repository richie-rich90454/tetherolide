package com.tetherolide.knowledge;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads the text shown by simple PDFs without a PDF library.
 *
 * <p>It walks indirect objects, inflates FlateDecode content streams and
 * interprets the text-showing operators (Tj, TJ, ' and "). Everything is
 * bounded so a hostile file cannot exhaust memory, and encrypted files are
 * rejected with a clear message instead of producing garbage.</p>
 */
public final class PdfTextExtractor {

    public static final int MAX_PAGES = 2000;
    public static final int MAX_STREAMS = 4000;
    public static final int MAX_DECODED_BYTES = 32 * 1024 * 1024;
    public static final int MAX_TEXT_CHARS = 2 * 1024 * 1024;

    private static final Pattern OBJECT_START =
        Pattern.compile("(\\d+)\\s+(\\d+)\\s+obj\\b");
    private static final Pattern PAGE_OBJECT =
        Pattern.compile("/Type\\s*/Page(?![a-zA-Z])");
    private static final Pattern ENCRYPT_REFERENCE =
        Pattern.compile("/Encrypt\\s+\\d+\\s+\\d+\\s+R");

    private int decodedBytes;
    private int textChars;

    /** Extracts readable text from the PDF bytes; throws for non-PDF or encrypted input. */
    public String extract(byte[] data) throws IOException {
        if (data == null || data.length == 0) {
            throw new IOException("The PDF file is empty");
        }
        String raw = new String(data, StandardCharsets.ISO_8859_1);
        if (raw.indexOf("%PDF-") < 0) {
            throw new IOException("The file is not a PDF document");
        }
        if (ENCRYPT_REFERENCE.matcher(raw).find()) {
            throw new IOException("Encrypted PDFs are not supported; remove the password first");
        }
        int pages = countMatches(PAGE_OBJECT, raw);
        if (pages > MAX_PAGES) {
            throw new IOException("The PDF has " + pages + " pages; the limit is " + MAX_PAGES);
        }
        this.decodedBytes = 0;
        this.textChars = 0;
        StringBuilder text = new StringBuilder();
        Matcher objects = OBJECT_START.matcher(raw);
        int streams = 0;
        while (objects.find() && streams < MAX_STREAMS) {
            int objectStart = objects.end();
            int objectEnd = raw.indexOf("endobj", objectStart);
            if (objectEnd < 0) {
                break;
            }
            String body = raw.substring(objectStart, objectEnd);
            int streamAt = body.indexOf("stream");
            if (streamAt < 0) {
                continue;
            }
            String dictionary = body.substring(0, streamAt);
            if (skipStream(dictionary)) {
                continue;
            }
            byte[] streamBytes = streamBytes(body, streamAt);
            if (streamBytes == null) {
                continue;
            }
            streams++;
            byte[] decoded = decode(dictionary, streamBytes);
            if (decoded == null) {
                continue;
            }
            appendStreamText(text, new String(decoded, StandardCharsets.ISO_8859_1));
            if (this.textChars >= MAX_TEXT_CHARS) {
                break;
            }
        }
        String result = text.toString().trim();
        if (result.length() == 0) {
            throw new IOException("No extractable text was found in the PDF");
        }
        return result;
    }

    private static int countMatches(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static boolean skipStream(String dictionary) {
        return dictionary.indexOf("/Subtype /Image") >= 0
            || dictionary.indexOf("/Subtype/Image") >= 0
            || dictionary.indexOf("/Type /Font") >= 0
            || dictionary.indexOf("/Type/Font") >= 0
            || dictionary.indexOf("/Type /XRef") >= 0
            || dictionary.indexOf("/Type/XRef") >= 0
            || dictionary.indexOf("/Type /ObjStm") >= 0
            || dictionary.indexOf("/Type/ObjStm") >= 0
            || dictionary.indexOf("/Type /Metadata") >= 0
            || dictionary.indexOf("/Type/Metadata") >= 0;
    }

    private static byte[] streamBytes(String body, int streamAt) {
        int start = streamAt + "stream".length();
        if (start < body.length() && body.charAt(start) == '\r') {
            start++;
        }
        if (start < body.length() && body.charAt(start) == '\n') {
            start++;
        }
        int end = body.indexOf("endstream", start);
        if (end < 0) {
            return null; // why: a stream without an end marker is unreadable
        }
        if (end > start && body.charAt(end - 1) == '\n') {
            end--;
            if (end > start && body.charAt(end - 1) == '\r') {
                end--;
            }
        } else if (end > start && body.charAt(end - 1) == '\r') {
            end--;
        }
        return body.substring(start, end).getBytes(StandardCharsets.ISO_8859_1);
    }

    private byte[] decode(String dictionary, byte[] streamBytes) {
        boolean flate = dictionary.indexOf("FlateDecode") >= 0;
        boolean otherFilter = dictionary.indexOf("/Filter") >= 0 && !flate;
        if (otherFilter) {
            // Only FlateDecode is supported; other filters would need their own decoders.
            return null;
        }
        if (!flate) {
            return streamBytes;
        }
        return inflate(streamBytes);
    }

    private byte[] inflate(byte[] compressed) {
        int remaining = MAX_DECODED_BYTES - this.decodedBytes;
        if (remaining <= 0) {
            return null; // why: the decoded-byte budget is spent
        }
        Inflater inflater = new Inflater();
        inflater.setInput(compressed);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        try {
            while (!inflater.finished()) {
                int written = inflater.inflate(buffer);
                if (written == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) {
                        break;
                    }
                }
                output.write(buffer, 0, written);
                if (output.size() > remaining) {
                    // A single stream may not exceed the whole document budget.
                    return null;
                }
            }
        } catch (DataFormatException error) {
            return null; // why: malformed compressed data is unreadable
        } finally {
            inflater.end();
        }
        this.decodedBytes += output.size();
        return output.toByteArray();
    }

    private void appendStreamText(StringBuilder text, String content) {
        int index = 0;
        int length = content.length();
        List<String> pending = new ArrayList<String>();
        while (index < length && this.textChars < MAX_TEXT_CHARS) {
            char current = content.charAt(index);
            if (current == '(') {
                StringSpan span = literalString(content, index);
                pending.add(span.value);
                index = span.end;
            } else if (current == '<' && index + 1 < length && content.charAt(index + 1) != '<') {
                StringSpan span = hexString(content, index);
                pending.add(span.value);
                index = span.end;
            } else if (current == '[') {
                pending.clear();
                index++;
            } else if (Character.isLetter(current)) {
                int start = index;
                while (index < length && Character.isLetter(content.charAt(index))) {
                    index++;
                }
                String operator = content.substring(start, index);
                handleOperator(text, operator, pending);
                pending.clear();
            } else {
                index++;
            }
        }
    }

    private void handleOperator(StringBuilder text, String operator, List<String> pending) {
        if ("Tj".equals(operator) || "TJ".equals(operator)) {
            for (int index = 0; index < pending.size(); index++) {
                if (index > 0) {
                    appendSafe(text, " ");
                }
                appendSafe(text, pending.get(index));
            }
        } else if ("'".equals(operator) || "\"".equals(operator)) {
            appendSafe(text, "\n");
            for (int index = 0; index < pending.size(); index++) {
                appendSafe(text, pending.get(index));
            }
        } else if ("Td".equals(operator) || "TD".equals(operator)
                || "T*".equals(operator) || "BT".equals(operator) || "ET".equals(operator)) {
            appendSafe(text, "\n");
        }
    }

    private void appendSafe(StringBuilder text, String value) {
        for (int index = 0; index < value.length() && this.textChars < MAX_TEXT_CHARS; index++) {
            char current = value.charAt(index);
            if (current == '\n' || current == '\r') {
                if (text.length() > 0 && text.charAt(text.length() - 1) != '\n') {
                    text.append('\n');
                    this.textChars++;
                }
            } else if (current == '\t' || (current >= 32 && current != 127)) {
                text.append(current);
                this.textChars++;
            }
        }
    }

    private static StringSpan literalString(String content, int open) {
        StringBuilder value = new StringBuilder();
        int depth = 1;
        int index = open + 1;
        while (index < content.length()) {
            char current = content.charAt(index);
            if (current == '\\') {
                index = escape(content, index + 1, value);
                continue;
            }
            if (current == '(') {
                depth++;
                value.append(current);
            } else if (current == ')') {
                depth--;
                if (depth == 0) {
                    return new StringSpan(value.toString(), index + 1);
                }
                value.append(current);
            } else {
                value.append(current);
            }
            index++;
        }
        return new StringSpan(value.toString(), index);
    }

    private static int escape(String content, int index, StringBuilder value) {
        if (index >= content.length()) {
            return index;
        }
        char current = content.charAt(index);
        if (appendSimpleEscape(current, value)) {
            return index + 1;
        }
        if (current >= '0' && current <= '7') {
            return appendOctal(content, index, value);
        }
        if (current == '\r') {
            return index + 1 < content.length() && content.charAt(index + 1) == '\n'
                ? index + 2 : index + 1;
        }
        if (current == '\n') {
            return index + 1;
        }
        value.append(current);
        return index + 1;
    }

    private static boolean appendSimpleEscape(char current, StringBuilder value) {
        if (current == 'n') {
            value.append('\n');
        } else if (current == 'r') {
            value.append('\r');
        } else if (current == 't') {
            value.append('\t');
        } else if (current == 'b') {
            value.append('\b');
        } else if (current == 'f') {
            value.append('\f');
        } else if (current == '(' || current == ')' || current == '\\') {
            value.append(current);
        } else {
            return false;
        }
        return true;
    }

    private static int appendOctal(String content, int index, StringBuilder value) {
        int result = 0;
        int digits = 0;
        while (digits < 3 && index < content.length()
                && content.charAt(index) >= '0' && content.charAt(index) <= '7') {
            result = result * 8 + (content.charAt(index) - '0');
            index++;
            digits++;
        }
        value.append((char) result);
        return index;
    }

    private static StringSpan hexString(String content, int open) {
        StringBuilder value = new StringBuilder();
        int index = open + 1;
        int high = -1;
        while (index < content.length()) {
            char current = content.charAt(index);
            index++;
            if (current == '>') {
                if (high >= 0) {
                    value.append((char) high);
                }
                return new StringSpan(value.toString(), index);
            }
            int digit = Character.digit(current, 16);
            if (digit < 0) {
                continue;
            }
            if (high < 0) {
                high = digit;
            } else {
                value.append((char) (high * 16 + digit));
                high = -1;
            }
        }
        return new StringSpan(value.toString(), index);
    }

    /** A parsed string plus the index just after its closing delimiter. */
    private static final class StringSpan {
        private final String value;
        private final int end;

        private StringSpan(String value, int end) {
            this.value = value;
            this.end = end;
        }
    }
}
