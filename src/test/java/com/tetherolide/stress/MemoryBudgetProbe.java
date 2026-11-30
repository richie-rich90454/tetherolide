package com.tetherolide.stress;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Verifies the 20 MiB budget for 100,000 stored messages with only a small page loaded. */
public class MemoryBudgetProbe {

    private static final int STORED_MESSAGES = 100000;
    private static final int CHUNK_SIZE = 5000;
    private static final int PAGE_SIZE = 100;
    private static final long BUDGET_BYTES = 20L * 1024L * 1024L;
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

            long baseline = settledHeap();
            insertMessages(repository, conversation.getId());

            List<ChatMessage> page = repository.messages(conversation.getId(), PAGE_SIZE, 0);
            Assertions.assertEquals(PAGE_SIZE, page.size());
            Assertions.assertEquals(STORED_MESSAGES - PAGE_SIZE + 1, page.get(0).getSequence());
            Assertions.assertEquals(STORED_MESSAGES, page.get(page.size() - 1).getSequence());
            page.clear();

            long after = settledHeap();
            long delta = after - baseline;
            System.out.println("[memory] heap before history: " + mb(baseline) + " MiB");
            System.out.println("[memory] heap after 100000 indexed messages and one page: "
                + mb(after) + " MiB");
            System.out.println("[memory] measured history delta: " + mb(delta) + " MiB");
            System.out.println("[memory] budget: " + mb(BUDGET_BYTES) + " MiB");
            System.out.println("[memory] page size: " + PAGE_SIZE + " of "
                + STORED_MESSAGES + " stored messages");

            Assertions.assertTrue(delta <= BUDGET_BYTES,
                "History memory " + mb(delta) + " MiB exceeds the 20 MiB budget");
        } finally {
            if (database != null) {
                database.close();
            }
            StressFiles.delete(directory);
        }
    }

    private static void insertMessages(ConversationRepository repository,
                                       java.util.UUID conversationId) {
        int inserted = 0;
        while (inserted < STORED_MESSAGES) {
            int count = Math.min(CHUNK_SIZE, STORED_MESSAGES - inserted);
            ArrayList<ChatMessage> chunk = new ArrayList<ChatMessage>(count);
            for (int index = 0; index < count; index++) {
                ChatMessage message = new ChatMessage();
                message.setConversationId(conversationId);
                message.setRole("user");
                message.setText("payload marker " + (inserted + index));
                message.setCreatedAt(1000L + inserted + index);
                chunk.add(message);
            }
            int saved = repository.appendMessages(chunk);
            Assertions.assertEquals(count, saved);
            inserted += saved;
            chunk.clear();
        }
        Assertions.assertEquals(STORED_MESSAGES, inserted);
    }

    private static long settledHeap() throws InterruptedException {
        Runtime runtime = Runtime.getRuntime();
        for (int attempt = 0; attempt < 3; attempt++) {
            runtime.gc();
            Thread.sleep(50L);
        }
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private static double mb(long byteCount) {
        return byteCount / (1024.0 * 1024.0);
    }
}
