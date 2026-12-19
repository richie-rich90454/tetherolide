package com.tetherolide.storage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Verifies AES database encryption, key handling and marker semantics. */
public final class DatabaseEncryptionTest {

    private Path directory;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-encrypted-");
    }

    @AfterEach
    public void tearDown() {
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void encryptedDatabaseIsReadableAfterReopen() throws Exception {
        DatabaseKey key = new DatabaseKey("correct horse battery staple".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        Database database = new Database(this.directory, key.duplicate());
        try {
            database.migrate();
            new SettingRepository(database).put("theme", "encrypted-dark");
        } finally {
            database.close();
        }
        Assertions.assertTrue(DatabaseEncryption.databaseFileIsEncrypted(this.directory));

        Database reopened = new Database(this.directory, key.duplicate());
        try {
            Assertions.assertEquals("encrypted-dark",
                    new SettingRepository(reopened).get("theme", ""));
        } finally {
            reopened.close();
            key.close();
        }
    }

    @Test
    public void wrongKeyCannotOpenEncryptedDatabase() throws Exception {
        DatabaseKey key = new DatabaseKey("right key".toCharArray(), DatabaseKey.SOURCE_PASSPHRASE);
        Database database = new Database(this.directory, key.duplicate());
        try {
            database.migrate();
        } finally {
            database.close();
        }
        DatabaseKey wrong = new DatabaseKey("wrong key".toCharArray(), DatabaseKey.SOURCE_PASSPHRASE);
        try {
            Assertions.assertThrows(java.sql.SQLException.class,
                    new OpenDatabase(this.directory, wrong.duplicate()));
        } finally {
            key.close();
            wrong.close();
        }
    }

    @Test
    public void encryptedFileWithoutMarkerIsDetected() throws Exception {
        DatabaseKey key = new DatabaseKey("marker test".toCharArray(), DatabaseKey.SOURCE_PASSPHRASE);
        Database database = new Database(this.directory, key.duplicate());
        try {
            database.migrate();
        } finally {
            database.close();
        }
        Files.deleteIfExists(this.directory.resolve(DatabaseEncryption.FILE_NAME));
        Assertions.assertTrue(DatabaseEncryption.databaseFileIsEncrypted(this.directory));
        DatabaseEncryption.write(this.directory, DatabaseKey.REFERENCE_PASSPHRASE, key.keyId());
        Assertions.assertEquals(key.keyId(),
                DatabaseEncryption.read(this.directory).keyId());
        key.close();
    }

    @Test
    public void plaintextDatabaseStillWorks() throws Exception {
        Database database = new Database(this.directory);
        try {
            database.migrate();
            new SettingRepository(database).put("theme", "plain");
        } finally {
            database.close();
        }
        Assertions.assertFalse(DatabaseEncryption.databaseFileIsEncrypted(this.directory));
        Database reopened = new Database(this.directory);
        try {
            Assertions.assertEquals("plain", new SettingRepository(reopened).get("theme", ""));
        } finally {
            reopened.close();
        }
    }

    @Test
    public void markerAndExceptionsNeverContainTheKey() throws Exception {
        String secret = "never-print-this-secret-value";
        DatabaseKey key = new DatabaseKey(secret.toCharArray(), DatabaseKey.SOURCE_PASSPHRASE);
        Database database = new Database(this.directory, key.duplicate());
        try {
            database.migrate();
        } finally {
            database.close();
        }
        DatabaseEncryption.write(this.directory, DatabaseKey.REFERENCE_PASSPHRASE, key.keyId());
        String marker = new String(Files.readAllBytes(
                this.directory.resolve(DatabaseEncryption.FILE_NAME)), StandardCharsets.UTF_8);
        Assertions.assertFalse(marker.contains(secret));
        Assertions.assertTrue(marker.contains(key.keyId()));

        DatabaseKey wrong = new DatabaseKey("a different key".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        Database wrongDatabase = new Database(this.directory, wrong.duplicate());
        try {
            wrongDatabase.connection();
            Assertions.fail("A wrong key must not open the database");
        } catch (Exception error) {
            Assertions.assertFalse(String.valueOf(error.getMessage()).contains(secret));
        } finally {
            wrongDatabase.close();
            key.close();
            wrong.close();
        }
    }

    @Test
    public void closingTheDatabaseZerosTheKey() throws Exception {
        DatabaseKey key = new DatabaseKey("zero me".toCharArray(), DatabaseKey.SOURCE_PASSPHRASE);
        Database database = new Database(this.directory, key);
        database.migrate();
        database.close();
        Assertions.assertTrue(key.isClosed());
        Assertions.assertThrows(IllegalStateException.class, new CopyKey(key));
    }

    @Test
    public void keyIdIsStableAndDoesNotRevealTheKey() {
        String first = DatabaseKey.keyIdOf("same key");
        String second = DatabaseKey.keyIdOf("same key");
        Assertions.assertEquals(first, second);
        Assertions.assertEquals(64, first.length());
        Assertions.assertNotEquals(first, DatabaseKey.keyIdOf("other key"));
        Assertions.assertFalse(first.contains("same"));
    }

    private static final class OpenDatabase implements Executable {

        private final Path directory;
        private final DatabaseKey key;

        OpenDatabase(Path directory, DatabaseKey key) {
            this.directory = directory;
            this.key = key;
        }

        public void execute() throws Throwable {
            Database database = new Database(this.directory, this.key);
            try {
                database.connection();
            } finally {
                database.close();
            }
        }
    }

    private static final class CopyKey implements Executable {

        private final DatabaseKey key;

        CopyKey(DatabaseKey key) {
            this.key = key;
        }

        public void execute() {
            this.key.copy();
        }
    }
}
