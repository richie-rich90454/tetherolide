package com.tetherolide.stress;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Verifies bounded history reads and index correctness at stress workloads. */
public class HistoryStressTest {

    private static final int PAGE_SIZE = 50;
    private static final int SAMPLE_COUNT = 5;
    private static final int BATCH_SIZE = 5000;

    // The million-message workload is deliberately long; the global 600 s default is for ordinary tests.
    @Test
    @Timeout(1800)
    public void paginatedHistoryStaysBoundedAndSearchFindsSampledMessages() throws Exception {
        int total = StressConfig.messages();
        Path directory = StressFiles.newDirectory("tetherolide-history-");
        Database database = null;
        try {
            database = new Database(directory);
            database.migrate();
            ConversationRepository repository = new ConversationRepository(database);
            Conversation conversation = new Conversation();
            conversation.setTitle("stress history");
            repository.save(conversation);
            UUID conversationId = conversation.getId();

            Runtime runtime = Runtime.getRuntime();
            long heapBefore = runtime.totalMemory() - runtime.freeMemory();
            long appendStart = System.nanoTime();
            appendHistory(repository, conversationId, total);
            long appendElapsed = System.nanoTime() - appendStart;
            long heapAfter = runtime.totalMemory() - runtime.freeMemory();
            System.out.println("[stress] appended " + total + " messages in "
                + (appendElapsed / 1000000.0) + " ms; heap delta "
                + ((heapAfter - heapBefore) / (1024.0 * 1024.0)) + " MiB");

            long readStart = System.nanoTime();
            int expectedPage = Math.min(PAGE_SIZE, total);
            List<ChatMessage> firstPage = repository.messages(conversationId, PAGE_SIZE, 0);
            long readElapsed = System.nanoTime() - readStart;
            System.out.println("[stress] first page of " + firstPage.size() + " messages read in "
                + (readElapsed / 1000000.0) + " ms");

            Assertions.assertEquals(expectedPage, firstPage.size());
            Assertions.assertEquals(total - expectedPage + 1, firstPage.get(0).getSequence());
            Assertions.assertEquals(total, firstPage.get(firstPage.size() - 1).getSequence());
            if (total > PAGE_SIZE) {
                Assertions.assertTrue(firstPage.size() < total);
                long boundary = firstPage.get(0).getSequence();
                int expectedNext = Math.min(PAGE_SIZE, total - expectedPage);
                List<ChatMessage> secondPage = repository.messages(conversationId, PAGE_SIZE, boundary);
                Assertions.assertEquals(expectedNext, secondPage.size());
                Assertions.assertEquals(boundary - expectedNext, secondPage.get(0).getSequence());
                Assertions.assertEquals(boundary - 1, secondPage.get(secondPage.size() - 1).getSequence());
            }

            for (int sample = 0; sample < SAMPLE_COUNT; sample++) {
                int index = (sample * total) / SAMPLE_COUNT;
                String token = "anchor" + index;
                Assertions.assertEquals(1, repository.searchCount(token), token);
                List<ChatMessage> hits = repository.search(token, 10, 0);
                Assertions.assertEquals(1, hits.size(), token);
                Assertions.assertEquals(index + 1, hits.get(0).getSequence(), token);
            }
        } finally {
            if (database != null) {
                database.close();
            }
            StressFiles.delete(directory);
        }
    }

    private static void appendHistory(ConversationRepository repository, UUID conversationId,
                                      int total) {
        int inserted = 0;
        while (inserted < total) {
            int count = Math.min(BATCH_SIZE, total - inserted);
            ArrayList<ChatMessage> batch = new ArrayList<ChatMessage>(count);
            for (int offset = 0; offset < count; offset++) {
                int index = inserted + offset;
                ChatMessage message = new ChatMessage();
                message.setConversationId(conversationId);
                message.setRole(index % 2 == 0 ? "user" : "assistant");
                message.setText(sampledIndex(index, total)
                    ? "history payload marker anchor" + index
                    : "history payload marker");
                message.setCreatedAt(1000L + index);
                batch.add(message);
            }
            Assertions.assertEquals(count, repository.appendMessages(batch));
            inserted += count;
        }
    }

    private static boolean sampledIndex(int index, int total) {
        for (int sample = 0; sample < SAMPLE_COUNT; sample++) {
            if (index == (sample * total) / SAMPLE_COUNT) {
                return true;
            }
        }
        return false;
    }
}
