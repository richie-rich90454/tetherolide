package com.tetherolide.conversation.advanced;

import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies that pin, archive, and rename updates persist. */
public final class ConversationFlagsTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;
    private ConversationFlags flags;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = AdvancedTestSupport.tempDirectory("tetherolide-flags-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
        this.flags = new ConversationFlags(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        AdvancedTestSupport.deleteTree(this.directory);
    }

    @Test
    public void flagsAndTitlePersist() {
        Conversation conversation = AdvancedTestSupport.conversation(this.database, "Before");
        UUID id = conversation.getId();

        Assertions.assertTrue(this.flags.pin(id));
        Assertions.assertTrue(this.conversations.find(id).isPinned());
        Assertions.assertTrue(this.flags.unpin(id));
        Assertions.assertFalse(this.conversations.find(id).isPinned());

        Assertions.assertTrue(this.flags.archive(id));
        Assertions.assertTrue(this.conversations.find(id).isArchived());
        Assertions.assertTrue(this.flags.unarchive(id));
        Assertions.assertFalse(this.conversations.find(id).isArchived());

        Assertions.assertTrue(this.flags.rename(id, "After"));
        Assertions.assertEquals("After", this.conversations.find(id).getTitle());
    }

    @Test
    public void unknownConversationReturnsFalse() {
        Assertions.assertFalse(this.flags.pin(UUID.randomUUID()));
        Assertions.assertFalse(this.flags.archive(UUID.randomUUID()));
        Assertions.assertFalse(this.flags.rename(UUID.randomUUID(), "Missing"));
    }
}
