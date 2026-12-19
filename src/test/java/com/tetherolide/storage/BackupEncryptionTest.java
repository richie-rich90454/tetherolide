package com.tetherolide.storage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies that backup exports are AES-GCM encrypted and checked before restore. */
public final class BackupEncryptionTest {

    private Path directory;
    private Database database;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-backup-encryption-");
        this.database = new Database(this.directory);
        this.database.migrate();
        new SettingRepository(this.database).put("theme", "backup-secret");
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void backupIsEncryptedAndRestoresWithTheSameKey() throws Exception {
        DatabaseKey key = new DatabaseKey("backup key one".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        try {
            BackupService service = new BackupService(this.database,
                    this.directory.resolve("attachments"), key);
            Path backup = service.backup(this.directory.resolve("backups"));
            service.verify(backup);

            byte[] payload = Files.readAllBytes(backup.resolve("database.sql"));
            Assertions.assertEquals('T', payload[0]);
            Assertions.assertFalse(new String(payload, StandardCharsets.UTF_8)
                    .contains("CREATE TABLE"));
            List<String> manifest = Files.readAllLines(backup.resolve("manifest.txt"),
                    StandardCharsets.UTF_8);
            Assertions.assertTrue(manifest.get(0).contains("AES-GCM"));
            Assertions.assertTrue(manifest.get(1).contains(key.keyId()));

            Path target = this.directory.resolve("restored");
            service.restore(backup, target);
            Database restored = new Database(target);
            try {
                Assertions.assertEquals("backup-secret",
                        new SettingRepository(restored).get("theme", ""));
            } finally {
                restored.close();
            }
        } finally {
            key.close();
        }
    }

    @Test
    public void wrongBackupKeyIsRejectedBeforeRestore() throws Exception {
        DatabaseKey key = new DatabaseKey("backup key two".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        DatabaseKey wrong = new DatabaseKey("not the backup key".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        try {
            BackupService service = new BackupService(this.database,
                    this.directory.resolve("attachments"), key);
            Path backup = service.backup(this.directory.resolve("backups"));
            BackupService wrongService = new BackupService(this.database,
                    this.directory.resolve("attachments"), wrong);
            Path target = this.directory.resolve("wrong-key-target");
            IllegalStateException error = Assertions.assertThrows(IllegalStateException.class,
                    new Restore(wrongService, backup, target));
            Assertions.assertTrue(error.getMessage().contains("does not match")
                    || error.getMessage().contains("key"), error.getMessage());
            Assertions.assertFalse(Files.exists(target.resolve("tetherolide.mv.db")));
        } finally {
            key.close();
            wrong.close();
        }
    }

    @Test
    public void encryptedDatabaseNeverWritesAPlaintextBackup() throws Exception {
        DatabaseKey databaseKey = new DatabaseKey("database key".toCharArray(),
                DatabaseKey.SOURCE_PASSPHRASE);
        Database encrypted = new Database(this.directory.resolve("encrypted"),
                databaseKey.duplicate());
        try {
            encrypted.migrate();
            new SettingRepository(encrypted).put("theme", "encrypted-backup");
            BackupService service = new BackupService(encrypted,
                    this.directory.resolve("encrypted-attachments"));
            Path backup = service.backup(this.directory.resolve("encrypted-backups"));
            service.verify(backup);
            byte[] payload = Files.readAllBytes(backup.resolve("database.sql"));
            Assertions.assertEquals('T', payload[0]);
        } finally {
            encrypted.close();
            databaseKey.close();
        }
    }

    private static final class Restore implements org.junit.jupiter.api.function.Executable {

        private final BackupService service;
        private final Path backup;
        private final Path target;

        Restore(BackupService service, Path backup, Path target) {
            this.service = service;
            this.backup = backup;
            this.target = target;
        }

        public void execute() {
            this.service.restore(this.backup, this.target);
        }
    }
}
