package com.tetherolide.policy;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/** Append-only JSONL audit trail with a SHA-256 hash chain. */
public final class AuditLog {

    public static final String DEFAULT_FILE_NAME = "permission-audit.jsonl";

    private static final String GENESIS = "0000000000000000000000000000000000000000000000000000000000000000";

    private final Path file;
    private String previousHash;
    private long sequence;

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
        this.previousHash = GENESIS;
        this.sequence = 0L;
        List<String> existing = readLines();
        if (!verifyChain(existing)) {
            throw new IOException("existing audit log is not a valid hash chain");
        }
        if (!existing.isEmpty()) {
            AuditLine last = parseLine(existing.get(existing.size() - 1));
            this.previousHash = last.hash;
            this.sequence = existing.size();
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
        try {
            Files.write(this.file, (line + "\n").getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException error) {
            throw new IllegalStateException("cannot append to audit log", error);
        }
        this.previousHash = hash;
        this.sequence = nextSequence;
    }

    public synchronized List<String> readAll() {
        return readLines();
    }

    public synchronized boolean verify() {
        return verifyChain(readLines());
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
            return null;
        }
        AuditLine line = new AuditLine();
        JsonParser parser = null;
        try {
            parser = new JsonFactory().createParser(text);
            while (parser.nextToken() != null) {
                if (parser.currentToken() != JsonToken.FIELD_NAME) {
                    continue;
                }
                String field = parser.currentName();
                JsonToken value = parser.nextToken();
                if (value != JsonToken.VALUE_STRING) {
                    return null;
                }
                if (field.equals("seq")) {
                    line.sequence = parser.getText();
                } else if (field.equals("time")) {
                    line.time = parser.getText();
                } else if (field.equals("previous")) {
                    line.previous = parser.getText();
                } else if (field.equals("payload")) {
                    line.payload = parser.getText();
                } else if (field.equals("hash")) {
                    line.hash = parser.getText();
                }
            }
        } catch (IOException error) {
            return null;
        } finally {
            if (parser != null) {
                try {
                    parser.close();
                } catch (IOException ignored) {
                    // why: close is best effort after a parse failure
                }
            }
        }
        if (line.sequence == null || line.time == null || line.previous == null
                || line.payload == null || line.hash == null) {
            return null;
        }
        return line;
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
