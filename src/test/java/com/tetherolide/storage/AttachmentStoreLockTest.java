package com.tetherolide.storage;

import com.tetherolide.domain.Attachment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies attachment writers and garbage collection share the database writer lock. */
public final class AttachmentStoreLockTest {

    private Path directory;
    private Path source;
    private Database database;
    private AttachmentStore attachments;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-attachment-lock-");
        this.source = this.directory.resolve("source.txt");
        Files.write(this.source, "lock test content".getBytes(StandardCharsets.UTF_8));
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
    public void storeWaitsForTheWriterLock() throws Exception {
        final Attachment[] stored = new Attachment[1];
        final Throwable[] failure = new Throwable[1];
        Thread thread = new Thread(new Runnable() {
            public void run() {
                try {
                    stored[0] = attachments.store(source, "source.txt", "text/plain");
                } catch (Throwable error) {
                    failure[0] = error;
                }
            }
        });

        ConversationRepository.acquireWriterLock(this.database);
        try {
            thread.start();
            Thread.sleep(500L);
            Assertions.assertTrue(thread.isAlive(),
                    "store must wait while another thread holds the writer lock");
        } finally {
            ConversationRepository.releaseWriterLock(this.database);
        }
        thread.join(10000L);

        Assertions.assertFalse(thread.isAlive());
        Assertions.assertNull(failure[0], failure[0] == null ? "" : failure[0].getMessage());
        Assertions.assertNotNull(stored[0]);
    }

    @Test
    public void garbageCollectionWaitsForTheWriterLock() throws Exception {
        final Throwable[] failure = new Throwable[1];
        Thread thread = new Thread(new Runnable() {
            public void run() {
                try {
                    attachments.deleteUnreferenced();
                } catch (Throwable error) {
                    failure[0] = error;
                }
            }
        });

        ConversationRepository.acquireWriterLock(this.database);
        try {
            thread.start();
            Thread.sleep(500L);
            Assertions.assertTrue(thread.isAlive(),
                    "garbage collection must wait while another thread holds the writer lock");
        } finally {
            ConversationRepository.releaseWriterLock(this.database);
        }
        thread.join(10000L);

        Assertions.assertFalse(thread.isAlive());
        Assertions.assertNull(failure[0], failure[0] == null ? "" : failure[0].getMessage());
    }
}
