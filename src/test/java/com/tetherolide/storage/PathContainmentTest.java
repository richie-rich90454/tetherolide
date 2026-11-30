package com.tetherolide.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Attachment and backup paths stay inside their authorized roots. */
public final class PathContainmentTest {

    private Path directory;
    private Database database;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-containment-");
        this.database = new Database(this.directory);
        this.database.migrate();
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void tamperedStorageKeyCannotEscapeAttachmentsRoot() throws Exception {
        Path root = this.directory.resolve("attachments");
        Files.createDirectories(root);
        UUID id = UUID.randomUUID();
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO attachments (id, sha256, size_bytes, media_type, storage_key, "
                    + "file_name, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                statement.setBytes(2, new byte[32]);
                statement.setLong(3, 4L);
                statement.setString(4, "text/plain");
                statement.setString(5, "../../outside.txt");
                statement.setString(6, "outside.txt");
                statement.setLong(7, System.currentTimeMillis());
                statement.executeUpdate();
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
        Assertions.assertNull(new AttachmentStore(root, this.database).open(id));
    }

    @Test
    public void symlinkInsideAttachmentsRootIsNotFollowed() throws Exception {
        Path outside = this.directory.resolve("outside");
        Files.createDirectories(outside);
        Path outsideFile = outside.resolve("secret.txt");
        Files.write(outsideFile, "outside payload".getBytes(StandardCharsets.UTF_8));
        Path root = this.directory.resolve("attachments");
        Files.createDirectories(root);
        Path link = root.resolve("escape");
        try {
            Files.createSymbolicLink(link, outside.toAbsolutePath());
        } catch (IOException error) {
            Assumptions.assumeTrue(false, "symlinks are unavailable on this platform");
        } catch (UnsupportedOperationException error) {
            Assumptions.assumeTrue(false, "symlinks are unavailable on this platform");
        }

        new AttachmentStore(root, this.database).deleteUnreferenced();
        Assertions.assertTrue(Files.exists(outsideFile),
            "garbage collection followed a symlink outside the root");

        BackupService service = new BackupService(this.database, root);
        Path backup = service.backup(this.directory.resolve("backups"));
        String manifest = new String(Files.readAllBytes(backup.resolve("manifest.txt")),
            StandardCharsets.UTF_8);
        Assertions.assertFalse(manifest.contains("secret.txt"),
            "backup manifest included a file reached through a symlink");
    }
}
