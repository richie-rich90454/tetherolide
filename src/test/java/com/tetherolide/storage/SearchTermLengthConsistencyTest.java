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

/** Proves indexing and querying agree on the minimum searchable term length. */
public final class SearchTermLengthConsistencyTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-term-length-");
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
    public void oneCharacterTermsAreNeitherIndexedNorSearched() throws Exception {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setText("a bb cc");
        this.conversations.appendMessage(message);

        Assertions.assertEquals(0, this.termRows("a"),
                "a one-character term must not create a posting");
        Assertions.assertEquals(1, this.termRows("bb"));
        Assertions.assertEquals(0, this.conversations.search("a", 10, 0).size());
        Assertions.assertEquals(1, this.conversations.search("bb", 10, 0).size());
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
