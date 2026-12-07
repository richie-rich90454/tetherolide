package com.tetherolide.conversation;

import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies that saving stamps updatedAt before the row is written. */
public final class ConversationServiceTimestampTest {

    private Path directory;
    private Database database;
    private ConversationRepository repository;
    private ConversationService service;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-conversation-time-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.repository = new ConversationRepository(this.database);
        this.service = new ConversationService(this.repository);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        deleteTree(this.directory.toFile());
    }

    @Test
    public void savePersistsTheFreshTimestamp() {
        Conversation conversation = this.service.create("Timestamp", "chat");
        conversation.setUpdatedAt(1L);

        this.service.save(conversation);

        Conversation stored = this.repository.find(conversation.getId());
        Assertions.assertNotNull(stored);
        Assertions.assertTrue(stored.getUpdatedAt() > 1L,
                "the repository must persist the fresh updatedAt, not the stale one");
        Assertions.assertEquals(conversation.getUpdatedAt(), stored.getUpdatedAt());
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
