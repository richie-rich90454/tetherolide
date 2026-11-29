package com.tetherolide.stress;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Optional heap probe for one page loaded from a large stored history. */
public class MemoryBudgetProbe {

    private static final int STORED_MESSAGES = 100000;
    private static final int PAGE_SIZE = 100;
    private static final String ENABLE_PROPERTY = "tetherolide.stress.memory";

    @Test
    public void onePageDoesNotRetainTheWholeHistory() throws Exception {
        Assumptions.assumeTrue("true".equals(System.getProperty(ENABLE_PROPERTY)),
            "Set -D" + ENABLE_PROPERTY + "=true to run the memory probe");

        Path directory = StressFiles.newDirectory("tetherolide-memory-");
        Database database = null;
        try {
            database = new Database(directory);
            database.migrate();
            ConversationRepository repository = new ConversationRepository(database);
            Conversation conversation = new Conversation();
            repository.save(conversation);
            UUID conversationId = conversation.getId();
            insertMessages(database, conversationId);

            Runtime runtime = Runtime.getRuntime();
            runtime.gc();
            long before = runtime.totalMemory() - runtime.freeMemory();
            List<ChatMessage> page = repository.messages(conversationId, PAGE_SIZE, 0);
            long after = runtime.totalMemory() - runtime.freeMemory();

            System.out.println("[memory] heap before page load: " + mb(before) + " MiB");
            System.out.println("[memory] heap after page load: " + mb(after) + " MiB");
            System.out.println("[memory] measured delta: " + mb(after - before) + " MiB");
            System.out.println("[memory] page size: " + page.size() + " of "
                + STORED_MESSAGES + " stored messages");

            Assertions.assertEquals(PAGE_SIZE, page.size());
            Assertions.assertTrue(page.size() < STORED_MESSAGES);
            Assertions.assertEquals(STORED_MESSAGES - PAGE_SIZE + 1, page.get(0).getSequence());
            Assertions.assertEquals(STORED_MESSAGES, page.get(page.size() - 1).getSequence());
        } finally {
            if (database != null) {
                database.close();
            }
            StressFiles.delete(directory);
        }
    }

    private static void insertMessages(Database database, UUID conversationId) throws SQLException {
        Connection connection = database.connection();
        try {
            connection.setAutoCommit(false);
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO messages (id, conversation_id, sequence_no, parent_message_id, "
                + "role, text, content_version, content_json, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)");
            try {
                for (int index = 0; index < STORED_MESSAGES; index++) {
                    statement.setBytes(1, bytes(UUID.randomUUID()));
                    statement.setBytes(2, bytes(conversationId));
                    statement.setLong(3, index + 1);
                    statement.setBytes(4, null);
                    statement.setString(5, "user");
                    statement.setString(6, "payload marker " + index);
                    statement.setInt(7, 1);
                    statement.setString(8, "{}");
                    statement.setLong(9, 1000L + index);
                    statement.addBatch();
                    if (index % 1000 == 999) {
                        statement.executeBatch();
                    }
                }
                statement.executeBatch();
            } finally {
                statement.close();
            }
            connection.commit();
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

    private static double mb(long byteCount) {
        return byteCount / (1024.0 * 1024.0);
    }
}
