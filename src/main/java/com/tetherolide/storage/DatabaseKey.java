package com.tetherolide.storage;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * One secret that unlocks the database, plus its non-secret identifier.
 *
 * <p>The identifier is the SHA-256 of the key, so a marker file can say which
 * key a database needs without storing any key material. The key is a mutable
 * char array so {@link #close()} can overwrite it; callers must not keep their
 * own copy of the array.</p>
 */
public final class DatabaseKey implements AutoCloseable {

    /** Key material came from the operating-system credential vault. */
    public static final String SOURCE_OS_VAULT = "OS vault";
    /** Key material came from an operator-supplied passphrase. */
    public static final String SOURCE_PASSPHRASE = "passphrase";
    /** Marker reference recorded when the key lives in the OS vault. */
    public static final String REFERENCE_OS_VAULT = "os-vault";
    /** Marker reference recorded when the key comes from a passphrase. */
    public static final String REFERENCE_PASSPHRASE = "passphrase";

    /** Property that supplies the database passphrase; never persisted. */
    public static final String PASSPHRASE_PROPERTY = "tetherolide.database.passphrase";
    /** Environment variable that supplies the database passphrase. */
    public static final String PASSPHRASE_ENV = "TETHEROLIDE_DB_PASSPHRASE";
    /** Property that supplies the backup-encryption passphrase. */
    public static final String BACKUP_PASSPHRASE_PROPERTY = "tetherolide.backup.passphrase";
    /** Environment variable that supplies the backup-encryption passphrase. */
    public static final String BACKUP_PASSPHRASE_ENV = "TETHEROLIDE_BACKUP_PASSPHRASE";

    private static final int RANDOM_KEY_BYTES = 32;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private final char[] key;
    private final String keyId;
    private final String source;
    private boolean closed;

    public DatabaseKey(char[] keyValue, String sourceValue) {
        if (keyValue == null || keyValue.length == 0) {
            throw new IllegalArgumentException("Database key is required");
        }
        if (sourceValue == null || sourceValue.length() == 0) {
            throw new IllegalArgumentException("Database key source is required");
        }
        this.key = Arrays.copyOf(keyValue, keyValue.length);
        this.keyId = keyIdOf(this.key);
        this.source = sourceValue;
        this.closed = false;
    }

    /** Returns a copy of the key material so the caller can build a JDBC password. */
    public synchronized char[] copy() {
        if (this.closed) {
            throw new IllegalStateException("Database key is closed");
        }
        return Arrays.copyOf(this.key, this.key.length);
    }

    /** Non-secret identifier: hex SHA-256 of the key material. */
    public String keyId() {
        return this.keyId;
    }

    /** Human-readable origin such as "OS vault" or "passphrase". */
    public String source() {
        return this.source;
    }

    /** Marker reference that records where this key came from. */
    public String reference() {
        return SOURCE_OS_VAULT.equals(this.source) ? REFERENCE_OS_VAULT : REFERENCE_PASSPHRASE;
    }

    public synchronized boolean isClosed() {
        return this.closed;
    }

    /** Independent copy with its own key array, for a second database instance. */
    public DatabaseKey duplicate() {
        char[] copy = copy();
        try {
            return new DatabaseKey(copy, this.source);
        } finally {
            Arrays.fill(copy, '\0');
        }
    }

    /** The H2 password contract: file key, one space, then the user password. */
    public synchronized String h2Password(String userPassword) {
        if (this.closed) {
            throw new IllegalStateException("Database key is closed");
        }
        StringBuilder password = new StringBuilder(this.key.length + 1
                + (userPassword == null ? 0 : userPassword.length()));
        password.append(this.key);
        password.append(' ');
        if (userPassword != null) {
            password.append(userPassword);
        }
        return password.toString();
    }

    /** Overwrites the key material. Safe to call more than once. */
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        Arrays.fill(this.key, '\0');
        this.closed = true;
    }

    /** Generates a fresh random 256-bit key and returns it as hex characters. */
    public static char[] randomKey() {
        byte[] bytes = new byte[RANDOM_KEY_BYTES];
        new SecureRandom().nextBytes(bytes);
        char[] hex = new char[bytes.length * 2];
        for (int index = 0; index < bytes.length; index++) {
            hex[index * 2] = HEX[(bytes[index] >> 4) & 0x0F];
            hex[index * 2 + 1] = HEX[bytes[index] & 0x0F];
        }
        Arrays.fill(bytes, (byte) 0);
        return hex;
    }

    /** Hex SHA-256 of the key material; the value stored in the marker file. */
    public static String keyIdOf(char[] keyValue) {
        if (keyValue == null || keyValue.length == 0) {
            throw new IllegalArgumentException("Database key is required");
        }
        byte[] encoded = new String(keyValue).getBytes(StandardCharsets.UTF_8);
        try {
            return toHex(MessageDigest.getInstance("SHA-256").digest(encoded));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    /** Hex SHA-256 of the key material; the value stored in the marker file. */
    public static String keyIdOf(String keyValue) {
        if (keyValue == null || keyValue.length() == 0) {
            throw new IllegalArgumentException("Database key is required");
        }
        char[] characters = keyValue.toCharArray();
        try {
            return keyIdOf(characters);
        } finally {
            Arrays.fill(characters, '\0');
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder text = new StringBuilder(bytes.length * 2);
        for (int index = 0; index < bytes.length; index++) {
            text.append(HEX[(bytes[index] >> 4) & 0x0F]);
            text.append(HEX[bytes[index] & 0x0F]);
        }
        return text.toString();
    }
}
