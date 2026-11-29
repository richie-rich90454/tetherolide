package com.tetherolide.storage;

import com.tetherolide.domain.Attachment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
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
}
