package com.tetherolide.storage;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Proves the reused-statement indexing path stores the same postings as the batch path. */
public final class ConversationIndexingEquivalenceTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-indexing-");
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
    public void singleAndBatchIndexingStoreIdenticalPostings() throws Exception {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        String text = "alpha beta alpha Café CAFE gamma";

        ChatMessage single = message(conversation, text, 1000L);
        this.conversations.appendMessage(single);

        ChatMessage batched = message(conversation, text, 2000L);
        ArrayList<ChatMessage> batch = new ArrayList<ChatMessage>();
        batch.add(batched);
        this.conversations.appendMessages(batch);

        Assertions.assertEquals(this.postings(single.getId()), this.postings(batched.getId()));
        Assertions.assertTrue(this.postings(single.getId()).size() > 1);
        Assertions.assertEquals(1, this.termRows("cafe"));
        Assertions.assertEquals(1, this.termRows("alpha"));
    }

    private ChatMessage message(Conversation conversation, String text, long createdAt) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setRole("user");
        message.setText(text);
        message.setCreatedAt(createdAt);
        return message;
    }

    private List<String> postings(UUID documentId) throws SQLException {
        ArrayList<String> rows = new ArrayList<String>();
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "SELECT t.term, p.position FROM search_postings p "
                + "JOIN search_terms t ON t.id = p.term_id "
                + "WHERE p.document_id = ? ORDER BY t.term, p.position");
            try {
                statement.setBytes(1, bytes(documentId));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    rows.add(result.getString(1) + ":" + result.getInt(2));
                }
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
        return rows;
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

    private static byte[] bytes(UUID id) {
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(id.getMostSignificantBits());
        buffer.putLong(id.getLeastSignificantBits());
        return buffer.array();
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
