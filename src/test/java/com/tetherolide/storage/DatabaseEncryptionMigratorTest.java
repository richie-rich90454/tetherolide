package com.tetherolide.storage;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies the encryption migration, its rollback, and crash recovery. */
public final class DatabaseEncryptionMigratorTest {

    private Path directory;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-migrator-");
    }

    @AfterEach
    public void tearDown() {
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void migrateThenDecryptKeepsTheData() throws Exception {
        createPlaintextDatabase("migrated value");
        DatabaseKey key = new DatabaseKey("migration passphrase".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        try {
            DatabaseKey backup = key.duplicate();
            try {
                new DatabaseEncryptionMigrator(this.directory, null, key.duplicate(), backup).run();
            } finally {
                backup.close();
            }
            Assertions.assertTrue(DatabaseEncryption.exists(this.directory));
            Assertions.assertTrue(DatabaseEncryption.databaseFileIsEncrypted(this.directory));
            Assertions.assertEquals("migrated value", readTheme(key.duplicate()));

            DatabaseKey decryptBackup = key.duplicate();
            try {
                new DatabaseEncryptionMigrator(this.directory, key.duplicate(), null,
                        decryptBackup).run();
            } finally {
                decryptBackup.close();
            }
            Assertions.assertFalse(DatabaseEncryption.exists(this.directory));
            Assertions.assertFalse(DatabaseEncryption.databaseFileIsEncrypted(this.directory));
            Database plaintext = new Database(this.directory);
            try {
                Assertions.assertEquals("migrated value",
                        new SettingRepository(plaintext).get("theme", ""));
            } finally {
                plaintext.close();
            }
        } finally {
            key.close();
        }
    }

    @Test
    public void wrongKeyLeavesTheEncryptedDatabaseIntact() throws Exception {
        DatabaseKey key = new DatabaseKey("real migration key".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        createEncryptedDatabase(key, "kept value");
        DatabaseKey wrong = new DatabaseKey("wrong migration key".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        try {
            Assertions.assertThrows(IllegalStateException.class,
                    new RunMigration(new DatabaseEncryptionMigrator(this.directory,
                            wrong.duplicate(), null, wrong.duplicate())));
            Assertions.assertTrue(DatabaseEncryption.exists(this.directory));
            Assertions.assertEquals("kept value", readTheme(key.duplicate()));
        } finally {
            key.close();
            wrong.close();
        }
    }

    @Test
    public void interruptedSwapRollsBackAtStartup() throws Exception {
        createPlaintextDatabase("rollback value");
        DatabaseMigrationState.captureRollback(this.directory);
        String missingKeyId = DatabaseKey.keyIdOf("a key that never wrote a marker");
        DatabaseMigrationState.write(this.directory, missingKeyId, true);

        String notice = DatabaseMigrationState.recover(this.directory);

        Assertions.assertTrue(notice.contains("Rolled back"), notice);
        Assertions.assertFalse(DatabaseMigrationState.exists(this.directory));
        Assertions.assertFalse(DatabaseEncryption.exists(this.directory));
        Database database = new Database(this.directory);
        try {
            Assertions.assertEquals("rollback value",
                    new SettingRepository(database).get("theme", ""));
        } finally {
            database.close();
        }
    }

    @Test
    public void completedSwapIsFinishedAtStartup() throws Exception {
        DatabaseKey key = new DatabaseKey("finished key".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        try {
            createEncryptedDatabase(key, "finished value");
            DatabaseMigrationState.write(this.directory, key.keyId(), true);
            String notice = DatabaseMigrationState.recover(this.directory);
            Assertions.assertTrue(notice.contains("Finished"), notice);
            Assertions.assertFalse(DatabaseMigrationState.exists(this.directory));
            Assertions.assertEquals("finished value", readTheme(key.duplicate()));
        } finally {
            key.close();
        }
    }

    @Test
    public void migrateRefusesAnAlreadyEncryptedDatabase() throws Exception {
        DatabaseKey key = new DatabaseKey("already encrypted".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        try {
            createEncryptedDatabase(key, "value");
            Assertions.assertThrows(IllegalStateException.class,
                    new RunMigration(new DatabaseEncryptionMigrator(this.directory, null,
                            key.duplicate(), key.duplicate())));
        } finally {
            key.close();
        }
    }

    private void createPlaintextDatabase(String theme) throws Exception {
        Database database = new Database(this.directory);
        try {
            database.migrate();
            new SettingRepository(database).put("theme", theme);
        } finally {
            database.close();
        }
    }

    private void createEncryptedDatabase(DatabaseKey key, String theme) throws Exception {
        Database database = new Database(this.directory, key.duplicate());
        try {
            database.migrate();
            new SettingRepository(database).put("theme", theme);
        } finally {
            database.close();
        }
        DatabaseEncryption.write(this.directory, key.reference(), key.keyId());
    }

    private String readTheme(DatabaseKey key) throws Exception {
        Database database = new Database(this.directory, key);
        try {
            return new SettingRepository(database).get("theme", "");
        } finally {
            database.close();
        }
    }

    private static final class RunMigration implements org.junit.jupiter.api.function.Executable {

        private final DatabaseEncryptionMigrator migrator;

        RunMigration(DatabaseEncryptionMigrator migrator) {
            this.migrator = migrator;
        }

        public void execute() throws Throwable {
            this.migrator.run();
        }
    }
}
