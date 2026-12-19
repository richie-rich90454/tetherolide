package com.tetherolide.storage;

import com.tetherolide.domain.Attachment;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies online backups, manifests, hash verification and safe restore. */
public final class BackupServiceTest {

    private Path directory;
    private Database database;
    private Database restored;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-backup-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.restored = null;
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        if (this.restored != null) {
            this.restored.close();
        }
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
        int entries = 0;
        for (int index = 0; index < lines.size(); index++) {
            if (!lines.get(index).startsWith("cipher:")
                    && !lines.get(index).startsWith("keyId:")) {
                entries++;
            }
        }
        Assertions.assertEquals(2, entries);

        Files.write(backup.resolve("database.sql"),
                "tampered".getBytes(StandardCharsets.UTF_8),
                java.nio.file.StandardOpenOption.APPEND);
        Assertions.assertThrows(IllegalStateException.class, new VerifyBackup(service, backup));
    }

    @Test
    public void restoreRoundTripPreservesConversationsAndAttachmentBytes() throws Exception {
        Path attachments = this.directory.resolve("attachments");
        AttachmentStore sourceStore = new AttachmentStore(attachments, this.database);
        ConversationRepository conversations = new ConversationRepository(this.database);

        Conversation conversation = new Conversation();
        conversation.setTitle("Restored conversation");
        conversations.save(conversation);
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setText("round trip payload");
        conversations.appendMessage(message);

        Path source = this.directory.resolve("payload.bin");
        byte[] bytes = new byte[] {1, 2, 3, 4, 5, 6, 7, 8};
        Files.write(source, bytes);
        Attachment attachment = sourceStore.store(source, "payload.bin", "application/octet-stream");

        BackupService service = new BackupService(this.database, attachments);
        Path backup = service.backup(this.directory.resolve("backups"));
        Path target = this.directory.resolve("restored");
        service.restore(backup, target);

        this.restored = new Database(target);
        ConversationRepository restoredConversations = new ConversationRepository(this.restored);
        Conversation found = restoredConversations.find(conversation.getId());
        Assertions.assertNotNull(found);
        Assertions.assertEquals("Restored conversation", found.getTitle());
        List<ChatMessage> messages = restoredConversations.messages(conversation.getId(), 10, 0);
        Assertions.assertEquals(1, messages.size());
        Assertions.assertEquals("round trip payload", messages.get(0).getText());

        AttachmentStore restoredStore = new AttachmentStore(target.resolve("attachments"), this.restored);
        Path restoredFile = restoredStore.open(attachment.getId());
        Assertions.assertNotNull(restoredFile);
        Assertions.assertArrayEquals(bytes, Files.readAllBytes(restoredFile));
    }

    @Test
    public void tamperedManifestFailsBeforeWriting() throws Exception {
        BackupService service = new BackupService(this.database, this.directory.resolve("attachments"));
        Path backup = service.backup(this.directory.resolve("backups"));

        Path manifest = backup.resolve("manifest.txt");
        List<String> lines = Files.readAllLines(manifest, StandardCharsets.UTF_8);
        String hash = lines.get(0);
        String changed = "f".equals(hash.substring(0, 1)) ? "0" + hash.substring(1) : "f" + hash.substring(1);
        lines.set(0, changed);
        Files.write(manifest, lines, StandardCharsets.UTF_8);

        Path target = this.directory.resolve("tampered-target");
        Assertions.assertThrows(IllegalStateException.class, new RestoreBackup(service, backup, target));
        Assertions.assertFalse(Files.exists(target.resolve("tetherolide.mv.db")));
    }

    @Test
    public void liveDirectoryTargetIsRejected() throws Exception {
        BackupService service = new BackupService(this.database, this.directory.resolve("attachments"));
        Path backup = service.backup(this.directory.resolve("backups"));
        SettingRepository settings = new SettingRepository(this.database);
        settings.put("theme", "dark");

        IllegalStateException error = Assertions.assertThrows(IllegalStateException.class,
                new RestoreBackup(service, backup, this.directory));
        Assertions.assertTrue(error.getMessage().contains("live database directory"), error.getMessage());
        Assertions.assertEquals("dark", settings.get("theme", "missing"));
    }

    @Test
    public void partialBackupLeavesNoSwappedDatabase() throws Exception {
        Path attachments = this.directory.resolve("attachments");
        AttachmentStore sourceStore = new AttachmentStore(attachments, this.database);
        Path source = this.directory.resolve("payload.bin");
        Files.write(source, new byte[] {9, 8, 7, 6});
        sourceStore.store(source, "payload.bin", "application/octet-stream");

        BackupService service = new BackupService(this.database, attachments);
        Path backup = service.backup(this.directory.resolve("backups"));

        File[] keys = attachments.toFile().listFiles();
        Assertions.assertNotNull(keys);
        for (int index = 0; index < keys.length; index++) {
            StorageTestSupport.deleteTree(keys[index].toPath());
        }

        Path target = this.directory.resolve("partial-target");
        Assertions.assertThrows(IllegalStateException.class, new RestoreBackup(service, backup, target));
        Assertions.assertFalse(Files.exists(target.resolve("tetherolide.mv.db")));

        File[] entries = this.directory.toFile().listFiles();
        for (int index = 0; index < entries.length; index++) {
            Assertions.assertFalse(entries[index].getName().startsWith(".tetherolide-restore-"),
                    "A staging directory was left behind");
        }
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

    /** Named callback used because lambdas are prohibited by the project style. */
    private static final class RestoreBackup implements org.junit.jupiter.api.function.Executable {

        private final BackupService service;
        private final Path backup;
        private final Path target;

        RestoreBackup(BackupService service, Path backup, Path target) {
            this.service = service;
            this.backup = backup;
            this.target = target;
        }

        @Override
        public void execute() {
            this.service.restore(this.backup, this.target);
        }
    }
}
