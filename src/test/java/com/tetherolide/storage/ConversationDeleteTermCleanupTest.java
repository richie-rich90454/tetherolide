package com.tetherolide.storage;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies that deleting a conversation also removes only its unreferenced terms. */
public final class ConversationDeleteTermCleanupTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-delete-terms-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        deleteTree(this.directory.toFile());
    }

    @Test
    public void deleteDropsOnlyTermsNoOtherDocumentUses() throws Exception {
        Conversation first = new Conversation();
        this.conversations.save(first);
        Conversation second = new Conversation();
        this.conversations.save(second);
        this.append(first, "uniqueterm sharedterm");
        this.append(second, "sharedterm");

        this.conversations.delete(first.getId());

        Assertions.assertEquals(0, this.termRows("uniqueterm"),
                "a term used only by the deleted conversation must be removed");
        Assertions.assertEquals(1, this.termRows("sharedterm"),
                "a term still used by another conversation must remain");
        Assertions.assertEquals(1, this.conversations.search("sharedterm", 10, 0).size());
    }

    private void append(Conversation conversation, String text) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setText(text);
        this.conversations.appendMessage(message);
    }

    private int termRows(String term) throws SQLException {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM search_terms WHERE term = ?");
            try {
                statement.setString(1, term);
                ResultSet result = statement.executeQuery();
                return result.next() ? result.getInt(1) : 0;
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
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
