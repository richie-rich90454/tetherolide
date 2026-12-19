package com.tetherolide.policy;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/**
 * Append-only JSONL audit trail with a SHA-256 hash chain.
 *
 * <p>A small sidecar file remembers the chain tip (sequence, previous hash and byte
 * offset) so startup only verifies newly appended lines. Full verification of all
 * lines stays available on demand through {@link #verify()}.</p>
 */
public final class AuditLog {

    public static final String DEFAULT_FILE_NAME = "permission-audit.jsonl";

    private static final String GENESIS = "0000000000000000000000000000000000000000000000000000000000000000";

    private static final String STATE_SUFFIX = ".state";

    /** Window used to re-read the last complete line without loading the whole log. */
    private static final int BOUNDARY_WINDOW_BYTES = 64 * 1024;

    private final Path file;
    private final Path stateFile;
    private String previousHash;
    private long sequence;
    private long byteOffset;

    public AuditLog(Path directory) throws IOException {
        this(directory, DEFAULT_FILE_NAME);
    }

    public AuditLog(Path directory, String fileName) throws IOException {
        if (directory == null) {
            throw new IOException("audit directory is required");
        }
        Files.createDirectories(directory);
        String name = fileName == null || fileName.length() == 0 ? DEFAULT_FILE_NAME : fileName;
        this.file = directory.resolve(name);
        this.stateFile = directory.resolve(name + STATE_SUFFIX);
        this.previousHash = GENESIS;
        this.sequence = 0L;
        this.byteOffset = 0L;
        if (loadState()) {
            verifyIncremental();
        } else {
            verifyAll();
        }
    }

    public synchronized void append(PermissionRequest request, PermissionDecision decision) {
        if (request == null || decision == null) {
            return;
        }
        long nextSequence = this.sequence + 1L;
        String payload = eventText(request, decision);
        String material = this.previousHash + "|" + nextSequence + "|"
                + decision.getDecidedAt() + "|" + payload;
        String hash = sha256(material);
        String line = "{\"seq\":\"" + nextSequence + "\",\"time\":\"" + decision.getDecidedAt()
                + "\",\"previous\":\"" + this.previousHash + "\",\"payload\":\""
                + escape(payload) + "\",\"hash\":\"" + hash + "\"}";
        byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
        try {
            Files.write(this.file, bytes,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException error) {
            throw new IllegalStateException("cannot append to audit log", error);
        }
        this.previousHash = hash;
        this.sequence = nextSequence;
        this.byteOffset += bytes.length;
        try {
            writeState();
        } catch (IOException error) {
            throw new IllegalStateException("cannot update audit log state", error);
        }
    }

    public synchronized List<String> readAll() {
        return readLines();
    }

    /** Full chain verification; startup only checks the sidecar tip and new lines. */
    public synchronized boolean verify() {
        return verifyChain(readLines());
    }

    /** Startup path that trusts the sidecar tip and verifies only appended lines. */
    private void verifyIncremental() throws IOException {
        if (!boundaryMatches()) {
            verifyAll();
            return;
        }
        long size = Files.size(this.file);
        if (size > this.byteOffset) {
            byte[] tail = readRange(this.byteOffset, size);
            int start = 0;
            for (int index = 0; index < tail.length; index++) {
                if (tail[index] == '\n') {
                    String line = new String(tail, start, index - start, StandardCharsets.UTF_8);
                    if (!verifyNext(line)) {
                        throw new IOException("existing audit log is not a valid hash chain");
                    }
                    start = index + 1;
                }
            }
            if (start != tail.length) {
                // A partial trailing line means the log was not written by append.
                verifyAll();
                return;
            }
        }
        this.byteOffset = size;
        writeState();
    }

    /** Reads the whole log once, verifies it and refreshes the sidecar tip. */
    private void verifyAll() throws IOException {
        List<String> existing = readLines();
        if (!verifyChain(existing)) {
            throw new IOException("existing audit log is not a valid hash chain");
        }
        if (!existing.isEmpty()) {
            AuditLine last = parseLine(existing.get(existing.size() - 1));
            this.previousHash = last.hash;
            this.sequence = existing.size();
            this.byteOffset = Files.size(this.file);
        } else {
            this.previousHash = GENESIS;
            this.sequence = 0L;
            this.byteOffset = 0L;
        }
        writeState();
    }

    private boolean verifyNext(String text) {
        AuditLine line = parseLine(text);
        if (line == null || !line.sequence.equals(String.valueOf(this.sequence + 1L))
                || !line.previous.equals(this.previousHash)) {
            return false;
        }
        String material = this.previousHash + "|" + line.sequence + "|" + line.time + "|" + line.payload;
        if (!sha256(material).equals(line.hash)) {
            return false;
        }
        this.previousHash = line.hash;
        this.sequence++;
        return true;
    }

    /** Confirms the last line before the sidecar offset still matches its tip. */
    private boolean boundaryMatches() throws IOException {
        if (this.byteOffset == 0L) {
            return true;
        }
        long window = Math.min(this.byteOffset, BOUNDARY_WINDOW_BYTES);
        byte[] bytes = readRange(this.byteOffset - window, this.byteOffset);
        String text = new String(bytes, StandardCharsets.UTF_8);
        while (text.endsWith("\n")) {
            text = text.substring(0, text.length() - 1);
        }
        int newline = text.lastIndexOf('\n');
        if (newline < 0 && window < this.byteOffset) {
            // The window starts mid-line; fall back to a full read.
            return false;
        }
        String line = newline < 0 ? text : text.substring(newline + 1);
        AuditLine parsed = parseLine(line);
        if (parsed == null || !parsed.hash.equals(this.previousHash)
                || !parsed.sequence.equals(String.valueOf(this.sequence))) {
            return false;
        }
        // Recompute the tip so an in-place edit of the last line is still caught.
        String material = parsed.previous + "|" + parsed.sequence + "|" + parsed.time + "|" + parsed.payload;
        return sha256(material).equals(parsed.hash);
    }

    private boolean loadState() {
        try {
            if (!Files.exists(this.stateFile)) {
                return false;
            }
            List<String> state = Files.readAllLines(this.stateFile, StandardCharsets.UTF_8);
            if (state.size() < 3) {
                return false;
            }
            long storedSequence = Long.parseLong(state.get(0).trim());
            String storedHash = state.get(1).trim();
            long storedOffset = Long.parseLong(state.get(2).trim());
            if (storedSequence < 0L || storedOffset < 0L
                    || storedOffset > Files.size(this.file)
                    || storedHash.length() != GENESIS.length()) {
                return false;
            }
            this.sequence = storedSequence;
            this.previousHash = storedHash;
            this.byteOffset = storedOffset;
            return true;
        } catch (IOException error) {
            return false;
        } catch (NumberFormatException error) {
            return false;
        }
    }

    private void writeState() throws IOException {
        StringBuilder state = new StringBuilder();
        state.append(this.sequence).append('\n');
        state.append(this.previousHash).append('\n');
        state.append(this.byteOffset).append('\n');
        Files.write(this.stateFile, state.toString().getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
    }

    private byte[] readRange(long start, long end) throws IOException {
        long length = end - start;
        if (length < 0L || length > Integer.MAX_VALUE) {
            throw new IOException("audit log range is invalid");
        }
        RandomAccessFile reader = new RandomAccessFile(this.file.toFile(), "r");
        try {
            reader.seek(start);
            byte[] result = new byte[(int) length];
            reader.readFully(result);
            return result;
        } finally {
            reader.close();
        }
    }

    private static boolean verifyChain(List<String> lines) {
        String expectedPrevious = GENESIS;
        for (int index = 0; index < lines.size(); index++) {
            AuditLine line = parseLine(lines.get(index));
            if (line == null || !line.sequence.equals(String.valueOf(index + 1))
                    || !line.previous.equals(expectedPrevious)) {
                return false;
            }
            String material = expectedPrevious + "|" + line.sequence + "|" + line.time + "|" + line.payload;
            if (!sha256(material).equals(line.hash)) {
                return false;
            }
            expectedPrevious = line.hash;
        }
        return true;
    }

    private List<String> readLines() {
        try {
            if (!Files.exists(this.file)) {
                return new ArrayList<String>();
            }
            return new ArrayList<String>(Files.readAllLines(this.file, StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException("cannot read audit log", error);
        }
    }

    /** Records only metadata and the engine's own reason, never request arguments. */
    public static String eventText(PermissionRequest request, PermissionDecision decision) {
        String id = request.getId() == null ? "" : request.getId().toString();
        String reason = decision.getReason();
        if (reason == null) {
            reason = "";
        } else if (reason.length() > 300) {
            reason = reason.substring(0, 300);
        }
        return "{\"id\":\"" + escape(id) + "\",\"tool\":\"" + escape(request.getTool())
                + "\",\"operation\":\"" + escape(request.getOperation())
                + "\",\"outcome\":\"" + escape(decision.getOutcome().name())
                + "\",\"reason\":\"" + escape(reason) + "\"}";
    }

    private static AuditLine parseLine(String text) {
        if (text == null || text.trim().length() == 0) {
            return null; // why: a blank line is not a record
        }
        AuditLine line = new AuditLine();
        JsonParser parser = null;
        try {
            parser = new JsonFactory().createParser(text);
            if (!readFields(parser, line)) {
                // why: a non-string field means the line is not a valid audit record
                return null;
            }
        } catch (IOException error) {
            // why: an unreadable line is skipped instead of aborting the log
            return null;
        } finally {
            closeQuietly(parser);
        }
        if (!isComplete(line)) {
            // why: a partial record cannot be verified against the chain
            return null;
        }
        return line;
    }

    private static boolean readFields(JsonParser parser, AuditLine line) throws IOException {
        while (parser.nextToken() != null) {
            if (parser.currentToken() != JsonToken.FIELD_NAME) {
                continue;
            }
            String field = parser.currentName();
            JsonToken value = parser.nextToken();
            if (value != JsonToken.VALUE_STRING) {
                return false;
            }
            assignField(line, field, parser.getText());
        }
        return true;
    }

    private static void assignField(AuditLine line, String field, String value) {
        if (field.equals("seq")) {
            line.sequence = value;
        } else if (field.equals("time")) {
            line.time = value;
        } else if (field.equals("previous")) {
            line.previous = value;
        } else if (field.equals("payload")) {
            line.payload = value;
        } else if (field.equals("hash")) {
            line.hash = value;
        }
    }

    private static boolean isComplete(AuditLine line) {
        return line.sequence != null && line.time != null && line.previous != null
                && line.payload != null && line.hash != null;
    }

    private static void closeQuietly(JsonParser parser) {
        if (parser == null) {
            return;
        }
        try {
            parser.close();
        } catch (IOException ignored) {
            // why: close is best effort after a parse failure
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder text = new StringBuilder(bytes.length * 2);
            for (int index = 0; index < bytes.length; index++) {
                String part = Integer.toHexString(bytes[index] & 0xff);
                if (part.length() == 1) {
                    text.append('0');
                }
                text.append(part);
            }
            return text.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder text = new StringBuilder(value.length() + 16);
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '"') {
                text.append("\\\"");
            } else if (current == '\\') {
                text.append("\\\\");
            } else if (current == '\n') {
                text.append("\\n");
            } else if (current == '\r') {
                text.append("\\r");
            } else if (current == '\t') {
                text.append("\\t");
            } else if (current < 0x20) {
                text.append("\\u00").append(hex(current >> 4)).append(hex(current & 0x0f));
            } else {
                text.append(current);
            }
        }
        return text.toString();
    }

    private static char hex(int value) {
        if (value < 10) {
            return (char) ('0' + value);
        }
        return (char) ('a' + value - 10);
    }

    private static final class AuditLine {
        private String sequence;
        private String time;
        private String previous;
        private String payload;
        private String hash;
    }
}
