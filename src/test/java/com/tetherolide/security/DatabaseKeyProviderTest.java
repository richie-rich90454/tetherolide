package com.tetherolide.security;

import com.tetherolide.storage.Database;
import com.tetherolide.storage.DatabaseEncryption;
import com.tetherolide.storage.DatabaseKey;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies key resolution order: OS vault, passphrase, then prompt. */
public final class DatabaseKeyProviderTest {

    @TempDir
    Path directory;

    private String savedPassphrase;
    private String savedBackupPassphrase;

    @BeforeEach
    public void setUp() {
        this.savedPassphrase = System.getProperty(DatabaseKey.PASSPHRASE_PROPERTY);
        this.savedBackupPassphrase = System.getProperty(DatabaseKey.BACKUP_PASSPHRASE_PROPERTY);
        System.clearProperty(DatabaseKey.PASSPHRASE_PROPERTY);
        System.clearProperty(DatabaseKey.BACKUP_PASSPHRASE_PROPERTY);
    }

    @AfterEach
    public void tearDown() {
        restore(DatabaseKey.PASSPHRASE_PROPERTY, this.savedPassphrase);
        restore(DatabaseKey.BACKUP_PASSPHRASE_PROPERTY, this.savedBackupPassphrase);
    }

    @Test
    public void vaultKeyResolvesAndMatchesTheMarker() throws Exception {
        DatabaseKey key = createEncryptedDatabase("vault-passphrase");
        try {
            MemoryVault vault = new MemoryVault();
            vault.store(DatabaseKeyProvider.DATABASE_VAULT_REFERENCE, "vault-passphrase");
            DatabaseKeyProvider provider = new DatabaseKeyProvider(this.directory, vault);
            DatabaseKey resolved = provider.resolve();
            try {
                Assertions.assertEquals(key.keyId(), resolved.keyId());
                Assertions.assertEquals(DatabaseKey.SOURCE_OS_VAULT, resolved.source());
            } finally {
                resolved.close();
            }
            Assertions.assertFalse(provider.requiresPassphrase());
        } finally {
            key.close();
        }
    }

    @Test
    public void passphrasePropertyResolvesWhenNoVaultExists() throws Exception {
        DatabaseKey key = createEncryptedDatabase("property-passphrase");
        try {
            System.setProperty(DatabaseKey.PASSPHRASE_PROPERTY, "property-passphrase");
            DatabaseKeyProvider provider = new DatabaseKeyProvider(this.directory, null);
            DatabaseKey resolved = provider.resolve();
            try {
                Assertions.assertEquals(key.keyId(), resolved.keyId());
                Assertions.assertEquals(DatabaseKey.SOURCE_PASSPHRASE, resolved.source());
            } finally {
                resolved.close();
            }
        } finally {
            key.close();
        }
    }

    @Test
    public void markerWithoutAnyKeyNeedsAPrompt() throws Exception {
        DatabaseKey key = createEncryptedDatabase("prompt-passphrase");
        try {
            DatabaseKeyProvider provider = new DatabaseKeyProvider(this.directory, new MemoryVault());
            Assertions.assertNull(provider.resolve());
            Assertions.assertTrue(provider.requiresPassphrase());
        } finally {
            key.close();
        }
    }

    @Test
    public void mismatchedVaultKeyFailsBeforeOpening() throws Exception {
        DatabaseKey key = createEncryptedDatabase("real-passphrase");
        try {
            MemoryVault vault = new MemoryVault();
            vault.store(DatabaseKeyProvider.DATABASE_VAULT_REFERENCE, "different-passphrase");
            DatabaseKeyProvider provider = new DatabaseKeyProvider(this.directory, vault);
            IOException error = Assertions.assertThrows(IOException.class, new Resolve(provider));
            Assertions.assertTrue(error.getMessage().contains("does not match"), error.getMessage());
            Assertions.assertFalse(error.getMessage().contains("real-passphrase"));
        } finally {
            key.close();
        }
    }

    @Test
    public void encryptedFileWithoutMarkerFailsPrecisely() throws Exception {
        DatabaseKey key = createEncryptedDatabase("orphan-passphrase");
        try {
            java.nio.file.Files.delete(this.directory.resolve(DatabaseEncryption.FILE_NAME));
            DatabaseKeyProvider provider = new DatabaseKeyProvider(this.directory, new MemoryVault());
            IOException error = Assertions.assertThrows(IOException.class, new Resolve(provider));
            Assertions.assertTrue(error.getMessage().contains("marker is missing")
                    || error.getMessage().contains("is missing"), error.getMessage());
        } finally {
            key.close();
        }
    }

    @Test
    public void freshPlaintextDirectoryNeedsNoKey() throws Exception {
        DatabaseKeyProvider provider = new DatabaseKeyProvider(this.directory, new MemoryVault());
        Assertions.assertNull(provider.resolve());
        Assertions.assertFalse(provider.requiresPassphrase());
    }

    @Test
    public void existingPlaintextDatabaseIgnoresAStaleVaultKey() throws Exception {
        Database database = new Database(this.directory);
        try {
            database.migrate();
        } finally {
            database.close();
        }
        MemoryVault vault = new MemoryVault();
        vault.store(DatabaseKeyProvider.DATABASE_VAULT_REFERENCE, "key-for-another-directory");
        DatabaseKeyProvider provider = new DatabaseKeyProvider(this.directory, vault);
        Assertions.assertNull(provider.resolve());
    }

    @Test
    public void backupKeyComesFromItsOwnVaultEntry() throws Exception {
        MemoryVault vault = new MemoryVault();
        vault.store(DatabaseKeyProvider.BACKUP_VAULT_REFERENCE, "backup-passphrase");
        DatabaseKeyProvider provider = new DatabaseKeyProvider(this.directory, vault);
        DatabaseKey backup = provider.resolveBackupKey();
        try {
            Assertions.assertNotNull(backup);
            Assertions.assertEquals(DatabaseKey.keyIdOf("backup-passphrase"), backup.keyId());
        } finally {
            if (backup != null) {
                backup.close();
            }
        }
    }

    /** Creates an encrypted database and its marker; the caller closes the key. */
    private DatabaseKey createEncryptedDatabase(String passphrase) throws Exception {
        DatabaseKey key = new DatabaseKey(passphrase.toCharArray(), DatabaseKey.SOURCE_PASSPHRASE);
        Database database = new Database(this.directory, key.duplicate());
        try {
            database.migrate();
        } finally {
            database.close();
        }
        DatabaseEncryption.write(this.directory, key.reference(), key.keyId());
        return key;
    }

    private static void restore(String name, String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }

    private static final class Resolve implements org.junit.jupiter.api.function.Executable {

        private final DatabaseKeyProvider provider;

        Resolve(DatabaseKeyProvider provider) {
            this.provider = provider;
        }

        public void execute() throws Throwable {
            DatabaseKey key = this.provider.resolve();
            if (key != null) {
                key.close();
            }
        }
    }

    private static final class MemoryVault implements CredentialStore {

        private final Map<String, String> secrets = new HashMap<String, String>();

        public void store(String reference, String secret) throws IOException {
            this.secrets.put(reference, secret);
        }

        public String read(String reference) throws IOException {
            String secret = this.secrets.get(reference);
            if (secret == null) {
                throw new CredentialNotFoundException();
            }
            return secret;
        }

        public void delete(String reference) {
            this.secrets.remove(reference);
        }

        public List<String> list() {
            ArrayList<String> references = new ArrayList<String>(this.secrets.keySet());
            java.util.Collections.sort(references);
            return references;
        }
    }
}
