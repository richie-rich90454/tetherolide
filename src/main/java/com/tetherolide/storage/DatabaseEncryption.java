package com.tetherolide.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;

/**
 * Sidecar marker that says the database file is AES-encrypted and which key it
 * needs. It records only the key identifier, never key material.
 *
 * <p>The marker is written last during creation or migration, so a crash can
 * leave an encrypted database without a marker but never a marker pointing at a
 * plaintext database. Startup detects the first case from the H2 file header and
 * refuses to open instead of silently downgrading.</p>
 */
public final class DatabaseEncryption {

    public static final String FILE_NAME = "database-encryption.json";
    public static final String CIPHER_AES = "AES";
    public static final int VERSION = 1;

    /** First bytes of an H2 file encrypted with CIPHER=AES. */
    private static final byte[] ENCRYPTED_HEADER = {
        'H', '2', 'e', 'n', 'c', 'r', 'y', 'p', 't', '\n'
    };

    private final String cipher;
    private final String keyReference;
    private final String keyId;
    private final String createdAt;

    private DatabaseEncryption(String cipherValue, String keyReferenceValue,
            String keyIdValue, String createdAtValue) {
        this.cipher = cipherValue;
        this.keyReference = keyReferenceValue;
        this.keyId = keyIdValue;
        this.createdAt = createdAtValue;
    }

    public String cipher() {
        return this.cipher;
    }

    /** Where the key is expected to come from: "os-vault" or "passphrase". */
    public String keyReference() {
        return this.keyReference;
    }

    /** Hex SHA-256 of the required key; never the key itself. */
    public String keyId() {
        return this.keyId;
    }

    public String createdAt() {
        return this.createdAt;
    }

    /** The live H2 database file for a data directory. */
    public static Path databaseFile(Path dataDirectory) {
        return dataDirectory.resolve("tetherolide.mv.db");
    }

    public static boolean databaseFileExists(Path dataDirectory) {
        return Files.isRegularFile(databaseFile(dataDirectory));
    }

    /**
     * Reads the H2 file header. An encrypted database starts with a fixed
     * marker string that a plaintext database (which starts with "H2,") does not.
     */
    public static boolean databaseFileIsEncrypted(Path dataDirectory) {
        Path file = databaseFile(dataDirectory);
        if (!Files.isRegularFile(file)) {
            return false;
        }
        byte[] header = new byte[ENCRYPTED_HEADER.length];
        try {
            java.io.InputStream stream = Files.newInputStream(file);
            try {
                int read = 0;
                while (read < header.length) {
                    int count = stream.read(header, read, header.length - read);
                    if (count < 0) {
                        return false;
                    }
                    read += count;
                }
            } finally {
                stream.close();
            }
        } catch (IOException error) {
            return false;
        }
        for (int index = 0; index < ENCRYPTED_HEADER.length; index++) {
            if (header[index] != ENCRYPTED_HEADER[index]) {
                return false;
            }
        }
        return true;
    }

    public static boolean exists(Path dataDirectory) {
        return Files.isRegularFile(dataDirectory.resolve(FILE_NAME));
    }

    /** Returns the marker, or null when the database was never encrypted. */
    public static DatabaseEncryption read(Path dataDirectory) {
        Path file = dataDirectory.resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            return null; // why: no encryption marker file
        }
        String json;
        try {
            json = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + file + ": " + error.getMessage(), error);
        }
        return parse(json, file);
    }

    /** Writes the marker atomically after the encrypted database is verified. */
    public static void write(Path dataDirectory, String keyReference, String keyId) {
        if (keyReference == null || keyReference.length() == 0) {
            throw new IllegalArgumentException("Key reference is required");
        }
        if (keyId == null || keyId.length() != 64) {
            throw new IllegalArgumentException("Key identifier must be a hex SHA-256 value");
        }
        String json = "{\"version\":" + VERSION
                + ",\"cipher\":\"" + CIPHER_AES + "\""
                + ",\"keyReference\":\"" + clean(keyReference) + "\""
                + ",\"keyId\":\"" + clean(keyId) + "\""
                + ",\"createdAt\":\"" + Instant.now().toString() + "\"}\n";
        Path file = dataDirectory.resolve(FILE_NAME);
        Path temporary = null;
        try {
            Files.createDirectories(dataDirectory);
            temporary = Files.createTempFile(dataDirectory, ".database-encryption-", ".tmp");
            Files.write(temporary, json.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Could not write " + file + ": " + error.getMessage(), error);
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // A leftover temporary file is harmless and never read as a marker.
                }
            }
        }
    }

    public static void delete(Path dataDirectory) {
        try {
            Files.deleteIfExists(dataDirectory.resolve(FILE_NAME));
        } catch (IOException error) {
            throw new IllegalStateException("Could not remove the database encryption marker: "
                    + error.getMessage(), error);
        }
    }

    static DatabaseEncryption parse(String json, Path file) {
        if (json == null) {
            throw new IllegalStateException("Database encryption marker is empty: " + file);
        }
        int version = parseVersion(json, file);
        String cipher = parseString(json, "cipher", file);
        String keyReference = parseString(json, "keyReference", file);
        String keyId = parseString(json, "keyId", file);
        String createdAt = parseString(json, "createdAt", file);
        if (version != VERSION) {
            throw new IllegalStateException("Database encryption marker has unsupported version "
                    + version + ": " + file);
        }
        if (!CIPHER_AES.equals(cipher)) {
            throw new IllegalStateException("Database encryption marker has unsupported cipher "
                    + cipher + ": " + file);
        }
        if (!isHexSha256(keyId)) {
            throw new IllegalStateException("Database encryption marker has an invalid keyId: " + file);
        }
        return new DatabaseEncryption(cipher, keyReference, keyId, createdAt);
    }

    private static int parseVersion(String json, Path file) {
        String marker = "\"version\"";
        int start = json.indexOf(marker);
        if (start < 0) {
            throw new IllegalStateException("Database encryption marker is missing version: " + file);
        }
        int colon = json.indexOf(':', start + marker.length());
        int end = colon + 1;
        while (end < json.length() && Character.isDigit(json.charAt(end))) {
            end++;
        }
        try {
            return Integer.parseInt(json.substring(colon + 1, end).trim());
        } catch (NumberFormatException error) {
            throw new IllegalStateException("Database encryption marker has an invalid version: " + file);
        }
    }

    private static String parseString(String json, String name, Path file) {
        String marker = "\"" + name + "\"";
        int start = json.indexOf(marker);
        if (start < 0) {
            throw new IllegalStateException("Database encryption marker is missing " + name + ": " + file);
        }
        int colon = json.indexOf(':', start + marker.length());
        int open = colon < 0 ? -1 : json.indexOf('"', colon + 1);
        int close = open < 0 ? -1 : json.indexOf('"', open + 1);
        if (open < 0 || close < 0) {
            throw new IllegalStateException("Database encryption marker has an invalid "
                    + name + ": " + file);
        }
        return json.substring(open + 1, close);
    }

    private static boolean isHexSha256(String value) {
        if (value == null || value.length() != 64) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            boolean hex = (character >= '0' && character <= '9')
                    || (character >= 'a' && character <= 'f');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    private static String clean(String value) {
        return value.replace("\\", "").replace("\"", "");
    }
}
