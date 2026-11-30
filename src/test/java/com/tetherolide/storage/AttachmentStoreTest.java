package com.tetherolide.storage;

import com.tetherolide.domain.Attachment;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies streaming hashes, storage keys, and content deduplication. */
public final class AttachmentStoreTest {

    private Path directory;
    private Path source;
    private Database database;
    private AttachmentStore attachments;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-attachment-");
        this.source = this.directory.resolve("source.txt");
        Files.write(this.source, "tetherolide attachment content".getBytes(StandardCharsets.UTF_8));
        this.database = new Database(this.directory);
        this.database.migrate();
        this.attachments = new AttachmentStore(this.directory.resolve("attachments"), this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void storeComputesHashAndDeduplicatesIdenticalContent() throws Exception {
        byte[] content = "tetherolide attachment content".getBytes(StandardCharsets.UTF_8);
        String expected = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(content));

        Attachment first = this.attachments.store(this.source, "first.txt", "text/plain");
        Assertions.assertEquals(expected, first.getSha256());
        Assertions.assertEquals((long) content.length, first.getSizeBytes());
        Assertions.assertTrue(first.getStorageKey().startsWith(expected.substring(0, 2) + "/"));
        Assertions.assertTrue(Files.exists(this.attachments.open(first.getId())));

        Attachment second = this.attachments.store(this.source, "second.txt", "text/plain");
        Assertions.assertEquals(first.getId(), second.getId());
        Assertions.assertEquals(expected, second.getSha256());

        List<Attachment> all = this.attachments.list();
        Assertions.assertEquals(1, all.size());
        Assertions.assertArrayEquals(
                MessageDigest.getInstance("SHA-256").digest(content),
                this.attachments.hash(this.source));
    }

    @Test
    public void storeRecoversFromOrphanedTargetFile() throws Exception {
        byte[] content = "tetherolide attachment content".getBytes(StandardCharsets.UTF_8);
        String hex = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(content));
        Path orphan = this.directory.resolve("attachments")
                .resolve(hex.substring(0, 2)).resolve(hex.substring(2));
        Files.createDirectories(orphan.getParent());
        Files.write(orphan, content);

        Attachment attachment = this.attachments.store(this.source, "recovered.txt", "text/plain");

        Assertions.assertEquals(hex, attachment.getSha256());
        Assertions.assertArrayEquals(content,
                Files.readAllBytes(this.attachments.open(attachment.getId())));
        Assertions.assertEquals(1, this.attachments.list().size());
    }

    @Test
    public void garbageCollectionKeepsReferencedAndRecentContent() throws Exception {
        Attachment referenced = this.attachments.store(this.source, "referenced.txt", "text/plain");
        Path referencedFile = this.attachments.open(referenced.getId());
        Conversation conversation = new Conversation();
        new ConversationRepository(this.database).save(conversation);
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setText("attachment holder");
        new ConversationRepository(this.database).appendMessage(message);
        this.attachments.addReference(message.getId(), referenced.getId());
        setCreatedAt(referenced.getId(), System.currentTimeMillis() - 3L * 86400000L);

        Path recentSource = this.directory.resolve("recent.txt");
        Files.write(recentSource, "recent payload".getBytes(StandardCharsets.UTF_8));
        Attachment recent = this.attachments.store(recentSource, "recent.txt", "text/plain");
        Path recentFile = this.attachments.open(recent.getId());

        this.attachments.deleteUnreferenced();

        Assertions.assertTrue(Files.exists(referencedFile),
            "an old attachment with a message reference must survive collection");
        Assertions.assertTrue(Files.exists(recentFile),
            "an unreferenced attachment inside the grace period must survive collection");
        Assertions.assertEquals(2, this.attachments.list().size());
    }

    @Test
    public void garbageCollectionRemovesOldUnreferencedContent() throws Exception {
        Attachment attachment = this.attachments.store(this.source, "orphan.txt", "text/plain");
        Path file = this.attachments.open(attachment.getId());
        setCreatedAt(attachment.getId(), System.currentTimeMillis() - 3L * 86400000L);

        this.attachments.deleteUnreferenced();

        Assertions.assertFalse(Files.exists(file));
        Assertions.assertEquals(0, this.attachments.list().size());
    }

    private void setCreatedAt(java.util.UUID id, long timestamp) throws Exception {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "UPDATE attachments SET created_at = ? WHERE id = ?");
            try {
                statement.setLong(1, timestamp);
                statement.setBytes(2, StorageIds.toBytes(id));
                statement.executeUpdate();
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }
}
