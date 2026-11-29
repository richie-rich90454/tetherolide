package com.tetherolide.storage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies online backups, manifests, and hash verification. */
public final class BackupServiceTest {

    private Path directory;
    private Database database;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-backup-");
        this.database = new Database(this.directory);
        this.database.migrate();
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void backupManifestDetectsTampering() throws Exception {
        SettingRepository settings = new SettingRepository(this.database);
        settings.put("theme", "dark");

        Path source = this.directory.resolve("note.txt");
        Files.write(source, "backup payload".getBytes(StandardCharsets.UTF_8));
        AttachmentStore attachments = new AttachmentStore(this.directory.resolve("attachments"), this.database);
        attachments.store(source, "note.txt", "text/plain");

        BackupService service = new BackupService(this.database, this.directory.resolve("attachments"));
        Path backup = service.backup(this.directory.resolve("backups"));
        service.verify(backup);

        Path manifest = backup.resolve("manifest.txt");
        List<String> lines = Files.readAllLines(manifest, StandardCharsets.UTF_8);
        Assertions.assertEquals(2, lines.size());

        Files.write(backup.resolve("database.sql"),
                "tampered".getBytes(StandardCharsets.UTF_8),
                java.nio.file.StandardOpenOption.APPEND);
        Assertions.assertThrows(IllegalStateException.class, new VerifyBackup(service, backup));
    }

    /** Named callback used because lambdas are prohibited by the project style. */
    private static final class VerifyBackup implements org.junit.jupiter.api.function.Executable {

        private final BackupService service;
        private final Path backup;

        VerifyBackup(BackupService service, Path backup) {
            this.service = service;
            this.backup = backup;
        }

        @Override
        public void execute() {
            this.service.verify(this.backup);
        }
    }
}
