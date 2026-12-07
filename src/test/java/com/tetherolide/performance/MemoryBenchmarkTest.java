package com.tetherolide.performance;

import com.tetherolide.context.ContextBuilder;
import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import com.tetherolide.stress.StressFiles;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Heap and elapsed-time benchmark for context assembly and message persistence. */
public class MemoryBenchmarkTest {

    private static final int SNAPSHOT_COUNT = 10000;
    private static final int MESSAGE_ROWS = 1000;
    private static final int HISTORY_SIZE = 100;
    private static final int CONTEXT_TOKENS = 8000;
    private static final int PAGE_SIZE = 100;

    @Test
    public void contextAndMessageWorkloadStaysBounded() throws Exception {
        Path directory = StressFiles.newDirectory("tetherolide-memory-benchmark-");
        Database database = null;
        try {
            database = new Database(directory);
            database.migrate();
            ConversationRepository repository = new ConversationRepository(database);
            Conversation conversation = new Conversation();
            repository.save(conversation);
            UUID conversationId = conversation.getId();

            ArrayList<ChatMessage> history = buildHistory();

            ContextBuilder builder = new ContextBuilder();
            Runtime runtime = Runtime.getRuntime();
            runtime.gc(); // Baseline after a collection removes transient allocations.
            long heapBefore = runtime.totalMemory() - runtime.freeMemory();
            long start = System.nanoTime();

            ContextSnapshot lastSnapshot = null;
            for (int iteration = 0; iteration < SNAPSHOT_COUNT; iteration++) {
                lastSnapshot = builder.build("system", "workspace", "[]", history, CONTEXT_TOKENS);
            }
            appendRows(repository, conversationId);

            long elapsed = System.nanoTime() - start;
            runtime.gc(); // Re-measure after collection so retained objects dominate.
            long heapAfter = runtime.totalMemory() - runtime.freeMemory();
            List<ChatMessage> page = repository.messages(conversationId, PAGE_SIZE, 0);

            System.out.println("[benchmark] context snapshots: " + SNAPSHOT_COUNT);
            System.out.println("[benchmark] message rows: " + MESSAGE_ROWS);
            System.out.println("[benchmark] heap before: " + mb(heapBefore) + " MiB");
            System.out.println("[benchmark] heap after: " + mb(heapAfter) + " MiB");
            System.out.println("[benchmark] heap delta: " + mb(heapAfter - heapBefore) + " MiB");
            System.out.println("[benchmark] elapsed: " + (elapsed / 1000000.0) + " ms");

            verifyResults(lastSnapshot, page);
        } finally {
            if (database != null) {
                database.close();
            }
            StressFiles.delete(directory);
        }
    }

    private static ArrayList<ChatMessage> buildHistory() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        for (int index = 0; index < HISTORY_SIZE; index++) {
            ChatMessage message = new ChatMessage();
            message.setRole(index % 2 == 0 ? "user" : "assistant");
            message.setText("repeatable context payload " + index + " alpha beta gamma");
            history.add(message);
        }
        return history;
    }

    private static void appendRows(ConversationRepository repository, UUID conversationId)
            throws Exception {
        for (int index = 0; index < MESSAGE_ROWS; index++) {
            ChatMessage row = new ChatMessage();
            row.setConversationId(conversationId);
            row.setRole(index % 2 == 0 ? "user" : "assistant");
            row.setText("append marker alpha" + index + " beta gamma");
            row.setCreatedAt(1000L + index);
            repository.appendMessage(row);
        }
    }

    private static void verifyResults(ContextSnapshot lastSnapshot, List<ChatMessage> page) {
        Assertions.assertNotNull(lastSnapshot);
        Assertions.assertTrue(lastSnapshot.getTotalTokens() <= CONTEXT_TOKENS);
        Assertions.assertTrue(lastSnapshot.getMessages().size() <= PAGE_SIZE);
        Assertions.assertEquals(PAGE_SIZE, page.size());
        Assertions.assertTrue(page.size() < MESSAGE_ROWS);
        long expectedFirst = MESSAGE_ROWS - PAGE_SIZE + 1L;
        Assertions.assertEquals(expectedFirst, page.get(0).getSequence());
        long expectedLast = MESSAGE_ROWS;
        Assertions.assertEquals(expectedLast, page.get(page.size() - 1).getSequence());
    }

    private static double mb(long byteCount) {
        return byteCount / (1024.0 * 1024.0);
    }
}
