package com.tetherolide.security;

import com.tetherolide.storage.DatabaseEncryption;
import com.tetherolide.storage.DatabaseKey;
import com.tetherolide.storage.DatabaseMigrationState;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Resolves the database key from the operating-system vault or an operator
 * passphrase, and checks it against the encryption marker before the database
 * is opened.
 *
 * <p>The vault lookup goes straight to the platform store. It never uses the
 * settings-backed encrypted fallback, because those settings live inside the
 * database this key unlocks.</p>
 */
public final class DatabaseKeyProvider {

    public static final String DATABASE_VAULT_REFERENCE = "tetherolide.database.key";
    public static final String BACKUP_VAULT_REFERENCE = "tetherolide.database.backup-key";
    public static final String PASSPHRASE_PROPERTY = DatabaseKey.PASSPHRASE_PROPERTY;
    public static final String PASSPHRASE_ENV = DatabaseKey.PASSPHRASE_ENV;
    public static final String BACKUP_PASSPHRASE_PROPERTY = DatabaseKey.BACKUP_PASSPHRASE_PROPERTY;
    public static final String BACKUP_PASSPHRASE_ENV = DatabaseKey.BACKUP_PASSPHRASE_ENV;

    private final Path dataDirectory;
    private final CredentialStore vault;

    public DatabaseKeyProvider(Path dataDirectoryValue, CredentialStore vaultValue) {
        if (dataDirectoryValue == null) {
            throw new IllegalArgumentException("Data directory is required");
        }
        this.dataDirectory = dataDirectoryValue.toAbsolutePath().normalize();
        this.vault = vaultValue;
    }

    /** Uses the platform vault when present; a passphrase still works without it. */
    public static DatabaseKeyProvider forLocalVault(Path dataDirectory) {
        return new DatabaseKeyProvider(dataDirectory, CredentialStoreFactory.nativeVault());
    }

    public CredentialStore vault() {
        return this.vault;
    }

    /** Returns the marker, or null when the database is plaintext. */
    public DatabaseEncryption marker() {
        return DatabaseEncryption.read(this.dataDirectory);
    }

    /** True when the marker exists but no stored key or passphrase can unlock it. */
    public boolean requiresPassphrase() {
        DatabaseEncryption marker = marker();
        if (marker == null) {
            return false;
        }
        if (readKey(this.vault, DATABASE_VAULT_REFERENCE) != null) {
            return false;
        }
        return passphrase(PASSPHRASE_PROPERTY, PASSPHRASE_ENV) == null;
    }

    /**
     * Returns the database key, or null when the caller must prompt for a
     * passphrase. An encrypted database is never resolved to a plaintext open:
     * a mismatched key fails here with a precise message.
     */
    public DatabaseKey resolve() throws IOException {
        DatabaseMigrationState.recover(this.dataDirectory);
        DatabaseEncryption marker = marker();
        if (marker != null) {
            return resolveExisting(marker);
        }
        if (DatabaseEncryption.databaseFileExists(this.dataDirectory)) {
            if (DatabaseEncryption.databaseFileIsEncrypted(this.dataDirectory)) {
                throw new IOException("The database file is AES-encrypted but "
                        + DatabaseEncryption.FILE_NAME + " is missing from " + this.dataDirectory
                        + ". Restore the marker or decrypt the database with the migration tool; "
                        + "Tetherolide will not open it as plaintext.");
            }
            // An existing plaintext database is opened as plaintext even if the
            // vault holds a key for another data directory; H2 would reject the
            // key and the migration tool converts it deliberately.
            return null;
        }
        DatabaseKey vaultKey = readKey(this.vault, DATABASE_VAULT_REFERENCE);
        if (vaultKey != null) {
            return vaultKey;
        }
        String passphrase = passphrase(PASSPHRASE_PROPERTY, PASSPHRASE_ENV);
        return passphrase == null ? null : new DatabaseKey(passphrase.toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
    }

    private DatabaseKey resolveExisting(DatabaseEncryption marker) throws IOException {
        DatabaseKey vaultKey = readKey(this.vault, DATABASE_VAULT_REFERENCE);
        if (vaultKey != null) {
            return requireMatch(marker, vaultKey, "the OS vault");
        }
        String passphrase = passphrase(PASSPHRASE_PROPERTY, PASSPHRASE_ENV);
        if (passphrase != null) {
            DatabaseKey key = new DatabaseKey(passphrase.toCharArray(), DatabaseKey.SOURCE_PASSPHRASE);
            return requireMatch(marker, key, "the passphrase");
        }
        return null; // why: the marker matched no other key source
    }

    /** Builds and checks a key from a passphrase typed into the password dialog. */
    public DatabaseKey keyFromPassphrase(char[] passphrase) throws IOException {
        if (passphrase == null || passphrase.length == 0) {
            throw new IOException("A database passphrase is required");
        }
        DatabaseKey key = new DatabaseKey(passphrase, DatabaseKey.SOURCE_PASSPHRASE);
        DatabaseEncryption marker = marker();
        if (marker == null) {
            return key;
        }
        return requireMatch(marker, key, "the passphrase");
    }

    private DatabaseKey requireMatch(DatabaseEncryption marker, DatabaseKey key, String source)
            throws IOException {
        if (marker.keyId().equals(key.keyId())) {
            return key;
        }
        String actual = key.keyId();
        key.close();
        throw new IOException("The database key from " + source + " does not match "
                + DatabaseEncryption.FILE_NAME + " (expected keyId " + marker.keyId()
                + ", got " + actual + "). The database was not opened and no plaintext "
                + "fallback was attempted.");
    }

    /** Separate key for backup encryption, or null when none is configured. */
    public DatabaseKey resolveBackupKey() {
        DatabaseKey vaultKey = readKey(this.vault, BACKUP_VAULT_REFERENCE);
        if (vaultKey != null) {
            return vaultKey;
        }
        String passphrase = passphrase(BACKUP_PASSPHRASE_PROPERTY, BACKUP_PASSPHRASE_ENV);
        return passphrase == null ? null : new DatabaseKey(passphrase.toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
    }

    private static DatabaseKey readKey(CredentialStore store, String reference) {
        if (store == null) {
            return null; // why: no store means no key
        }
        try {
            String secret = store.read(reference);
            if (secret == null || secret.length() == 0) {
                return null; // why: an absent secret has no key
            }
            char[] characters = secret.toCharArray();
            try {
                return new DatabaseKey(characters, DatabaseKey.SOURCE_OS_VAULT);
            } finally {
                Arrays.fill(characters, '\0');
            }
        } catch (CredentialNotFoundException missing) {
            return null; // why: a missing credential has no key
        } catch (IOException unavailable) {
            // An unreadable vault behaves like an absent one; a passphrase can still unlock.
            return null;
        }
    }

    private static String passphrase(String property, String environment) {
        String value = System.getProperty(property);
        if (value == null || value.length() == 0) {
            value = System.getenv(environment);
        }
        return value == null || value.length() == 0 ? null : value;
    }
}
