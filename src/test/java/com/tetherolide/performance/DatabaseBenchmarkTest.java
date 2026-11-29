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
import org.junit.jupiter.api.Test;

/** Before-and-after benchmark for indexed pagination and inverted-index search. */
public class DatabaseBenchmarkTest {

    private static final String ROWS_PROPERTY = "tetherolide.benchmark.rows";
    private static final int DEFAULT_ROWS = 2000;
    private static final int PAGE_SIZE = 50;
    private static final int WARM_QUERIES = 20;
    private static final int SAMPLE_COUNT = 5;

    @Test
    public void indexedPaginationAndSearchReturnBoundedCorrectResults() throws Exception {
        int rows = rowCount();
        Path directory = StressFiles.newDirectory("tetherolide-database-benchmark-");
        Database database = null;
        try {
            database = new Database(directory);
            database.migrate();
            ConversationRepository repository = new ConversationRepository(database);
            Conversation conversation = new Conversation();
            repository.save(conversation);
            UUID conversationId = conversation.getId();

            long appendStart = System.nanoTime();
            ArrayList<ChatMessage> batch = new ArrayList<ChatMessage>();
            for (int index = 0; index < rows; index++) {
                ChatMessage message = new ChatMessage();
                message.setConversationId(conversationId);
                message.setRole(index % 2 == 0 ? "user" : "assistant");
                message.setText("benchmark marker anchor" + index + " shared token");
                message.setCreatedAt(1000L + index);
                batch.add(message);
            }
            repository.appendMessages(batch);
            long appendElapsed = System.nanoTime() - appendStart;

            long coldStart = System.nanoTime();
            List<ChatMessage> coldPage = repository.messages(conversationId, PAGE_SIZE, 0);
            long coldElapsed = System.nanoTime() - coldStart;

            long warmStart = System.nanoTime();
            List<ChatMessage> warmPage = null;
            for (int query = 0; query < WARM_QUERIES; query++) {
                warmPage = repository.messages(conversationId, PAGE_SIZE, 0);
            }
            long warmElapsed = System.nanoTime() - warmStart;

            long searchColdStart = System.nanoTime();
            int coldCount = repository.searchCount("anchor0");
            long searchColdElapsed = System.nanoTime() - searchColdStart;

            long searchWarmStart = System.nanoTime();
            int warmCount = 0;
            for (int query = 0; query < WARM_QUERIES; query++) {
                warmCount = repository.searchCount("anchor0");
            }
            long searchWarmElapsed = System.nanoTime() - searchWarmStart;

            System.out.println("[benchmark] corpus rows: " + rows);
            System.out.println("[benchmark] append: " + (appendElapsed / 1000000.0) + " ms");
            System.out.println("[benchmark] indexed pagination before (cold): "
                + (coldElapsed / 1000000.0) + " ms");
            System.out.println("[benchmark] indexed pagination after (warm avg): "
                + (warmElapsed / WARM_QUERIES / 1000000.0) + " ms");
            System.out.println("[benchmark] inverted search before (cold): "
                + (searchColdElapsed / 1000000.0) + " ms");
            System.out.println("[benchmark] inverted search after (warm avg): "
                + (searchWarmElapsed / WARM_QUERIES / 1000000.0) + " ms");

            Assertions.assertEquals(PAGE_SIZE, coldPage.size());
            Assertions.assertEquals(PAGE_SIZE, warmPage.size());
            long expectedFirst = rows - PAGE_SIZE + 1L;
            Assertions.assertEquals(expectedFirst, coldPage.get(0).getSequence());
            long expectedLast = rows;
            Assertions.assertEquals(expectedLast, coldPage.get(coldPage.size() - 1).getSequence());
            Assertions.assertTrue(coldPage.size() < rows);
            Assertions.assertEquals(1, coldCount);
            Assertions.assertEquals(1, warmCount);

            for (int sample = 0; sample < SAMPLE_COUNT; sample++) {
                int index = (sample * rows) / SAMPLE_COUNT;
                String token = "anchor" + index;
                Assertions.assertEquals(1, repository.searchCount(token), token);
                List<ChatMessage> hits = repository.search(token, PAGE_SIZE, 0);
                Assertions.assertEquals(1, hits.size(), token);
                Assertions.assertEquals(index + 1L, hits.get(0).getSequence(), token);
            }
        } finally {
            if (database != null) {
                database.close();
            }
            StressFiles.delete(directory);
        }
    }

    private static int rowCount() {
        String raw = System.getProperty(ROWS_PROPERTY);
        if (raw == null) {
            return DEFAULT_ROWS;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            if (parsed > 0) {
                return parsed;
            }
        } catch (NumberFormatException ignored) {
            // Invalid input keeps the documented default corpus size.
        }
        return DEFAULT_ROWS;
    }
}
