package com.tetherolide.performance;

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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Gated heap probe: loading one page must not retain a 2000-row corpus. */
public class BudgetProbeTest {

    private static final String ENABLE_PROPERTY = "tetherolide.budget.enabled";
    private static final int CORPUS_ROWS = 2000;
    private static final int PAGE_SIZE = 100;
    private static final long DELTA_CEILING_MIB = 64L;

    @Test
    public void onePageStaysBoundedAgainstHeapCeiling() throws Exception {
        Assumptions.assumeTrue("true".equals(System.getProperty(ENABLE_PROPERTY)),
            "Set -D" + ENABLE_PROPERTY + "=true to run the budget probe");

        Path directory = StressFiles.newDirectory("tetherolide-budget-probe-");
        Database database = null;
        try {
            database = new Database(directory);
            database.migrate();
            ConversationRepository repository = new ConversationRepository(database);
            Conversation conversation = new Conversation();
            repository.save(conversation);
            UUID conversationId = conversation.getId();
            generateCorpus(repository, conversationId);

            Runtime runtime = Runtime.getRuntime();
            runtime.gc(); // Baseline collection removes corpus-generation garbage first.
            long heapBefore = runtime.totalMemory() - runtime.freeMemory();
            List<ChatMessage> page = repository.messages(conversationId, PAGE_SIZE, 0);
            runtime.gc(); // A second collection leaves only the retained page in the delta.
            long heapAfter = runtime.totalMemory() - runtime.freeMemory();
            long delta = heapAfter - heapBefore;

            System.out.println("[budget] gate: -D" + ENABLE_PROPERTY + "=true");
            System.out.println("[budget] corpus rows: " + CORPUS_ROWS);
            System.out.println("[budget] page size: " + PAGE_SIZE);
            System.out.println("[budget] heap before page: " + mb(heapBefore) + " MiB");
            System.out.println("[budget] heap after page: " + mb(heapAfter) + " MiB");
            System.out.println("[budget] heap delta: " + mb(delta) + " MiB");
            System.out.println("[budget] heap delta ceiling: " + DELTA_CEILING_MIB + " MiB");

            Assertions.assertTrue(delta <= DELTA_CEILING_MIB * 1024L * 1024L,
                "Page load retained too much heap; ceiling is " + DELTA_CEILING_MIB + " MiB");
            Assertions.assertEquals(PAGE_SIZE, page.size());
            Assertions.assertTrue(page.size() < CORPUS_ROWS);
            Assertions.assertEquals(CORPUS_ROWS - PAGE_SIZE + 1L, page.get(0).getSequence());
            Assertions.assertEquals(CORPUS_ROWS, page.get(page.size() - 1).getSequence());
        } finally {
            if (database != null) {
                database.close();
            }
            StressFiles.delete(directory);
        }
    }

    private static void generateCorpus(ConversationRepository repository, UUID conversationId) {
        ArrayList<ChatMessage> batch = new ArrayList<ChatMessage>();
        for (int index = 0; index < CORPUS_ROWS; index++) {
            ChatMessage message = new ChatMessage();
            message.setConversationId(conversationId);
            message.setRole(index % 2 == 0 ? "user" : "assistant");
            message.setText("budget marker anchor" + index + " shared token");
            message.setCreatedAt(1000L + index);
            batch.add(message);
        }
        repository.appendMessages(batch);
    }

    private static double mb(long byteCount) {
        return byteCount / (1024.0 * 1024.0);
    }
}
