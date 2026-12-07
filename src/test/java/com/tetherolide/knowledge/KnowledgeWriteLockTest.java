package com.tetherolide.knowledge;

import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies knowledge writes share the database's single-writer lock. */
public final class KnowledgeWriteLockTest {

    private Path directory;
    private Database database;
    private KnowledgeRepository repository;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-knowledge-lock-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.repository = new KnowledgeRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        deleteTree(this.directory.toFile());
    }

    @Test
    public void saveWaitsForTheDatabaseWriterLock() throws Exception {
        final KnowledgeItem item = new KnowledgeItem();
        item.setTitle("Locked");
        item.setText("locked content");
        final Throwable[] failure = new Throwable[1];
        Thread thread = new Thread(new Runnable() {
            public void run() {
                try {
                    repository.save(item);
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
                    "knowledge save must wait while another thread holds the writer lock");
        } finally {
            ConversationRepository.releaseWriterLock(this.database);
        }
        thread.join(10000L);

        Assertions.assertFalse(thread.isAlive());
        Assertions.assertNull(failure[0], failure[0] == null ? "" : failure[0].getMessage());
        Assertions.assertNotNull(this.repository.find(item.getId()));
    }

    private static void deleteTree(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int index = 0; index < children.length; index++) {
                    deleteTree(children[index]);
                }
            }
        }
        file.delete();
    }
}
