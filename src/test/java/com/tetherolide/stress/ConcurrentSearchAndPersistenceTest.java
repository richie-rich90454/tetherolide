package com.tetherolide.stress;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import com.tetherolide.search.SearchService;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Concurrent search and persistence: writers append and index while readers search.
 * Bounded futures prove there is no deadlock, and the final index proves no corruption.
 */
@Timeout(300)
public class ConcurrentSearchAndPersistenceTest {

    private static final int WRITERS = 3;
    private static final int MESSAGES_PER_WRITER = 12;
    private static final int SEARCHERS = 3;
    private static final int SEARCH_ROUNDS = 20;
    private static final int SEARCH_LIMIT = 5;
    private static final int TOTAL_MESSAGES = WRITERS * MESSAGES_PER_WRITER;
    private static final long HEAP_BUDGET_BYTES = 256L * 1024L * 1024L;

    @Test
    public void concurrentWritersAndSearchersFinishWithoutDeadlockOrCorruption() throws Exception {
        Path directory = StressFiles.newDirectory("tetherolide-concurrent-search-");
        Database database = null;
        ExecutorService workers = Executors.newFixedThreadPool(WRITERS + SEARCHERS);
        try {
            database = new Database(directory);
            database.migrate();
            ConversationRepository repository = new ConversationRepository(database);
            SearchService search = new SearchService(database);
            Conversation conversation = new Conversation();
            conversation.setTitle("concurrent");
            repository.save(conversation);
            UUID conversationId = conversation.getId();

            long heapBefore = settledHeap();
            CountDownLatch gate = new CountDownLatch(1);
            ArrayList<Future<Integer>> futures = startWorkers(workers, repository, search,
                conversationId, gate);
            gate.countDown();
            int appended = total(futures, 0, WRITERS);
            int searched = total(futures, WRITERS, futures.size());
            Assertions.assertEquals(TOTAL_MESSAGES, appended);
            Assertions.assertEquals(SEARCHERS * SEARCH_ROUNDS, searched);

            assertIndexedResults(repository, search, conversationId);

            long heapDelta = settledHeap() - heapBefore;
            System.out.println("[stress] concurrent search heap delta: "
                + (heapDelta / (1024.0 * 1024.0)) + " MiB");
            Assertions.assertTrue(heapDelta < HEAP_BUDGET_BYTES,
                "Concurrent workload retained " + heapDelta + " bytes");
        } finally {
            workers.shutdownNow();
            if (database != null) {
                database.close();
            }
            StressFiles.delete(directory);
        }
    }

    private ArrayList<Future<Integer>> startWorkers(ExecutorService workers,
            ConversationRepository repository, SearchService search, UUID conversationId,
            CountDownLatch gate) {
        ArrayList<Future<Integer>> futures = new ArrayList<Future<Integer>>();
        for (int index = 0; index < WRITERS; index++) {
            futures.add(workers.submit(new Writer(repository, conversationId, index, gate)));
        }
        for (int index = 0; index < SEARCHERS; index++) {
            futures.add(workers.submit(new Searcher(search, index, gate)));
        }
        return futures;
    }

    private int total(ArrayList<Future<Integer>> futures, int from, int to) throws Exception {
        int sum = 0;
        for (int index = from; index < to; index++) {
            sum += futures.get(index).get(240, TimeUnit.SECONDS).intValue();
        }
        return sum;
    }

    private void assertIndexedResults(ConversationRepository repository, SearchService search,
            UUID conversationId) {
        SearchQuery all = new SearchQuery();
        all.setText("concurrency");
        all.setLimit(TOTAL_MESSAGES + 10);
        List<SearchHit> hits = search.search(all);
        Assertions.assertEquals(TOTAL_MESSAGES, hits.size());
        for (int index = 0; index < hits.size(); index++) {
            SearchHit hit = hits.get(index);
            Assertions.assertEquals("user", hit.getRole());
            Assertions.assertTrue(hit.getSnippet().length() <= 200);
        }
        for (int writer = 0; writer < WRITERS; writer++) {
            int sample = MESSAGES_PER_WRITER / 2;
            SearchQuery unique = new SearchQuery();
            unique.setText("w" + writer + "m" + sample);
            unique.setLimit(10);
            Assertions.assertEquals(1, search.search(unique).size());
        }
        List<ChatMessage> page = repository.messages(conversationId, 10, 0);
        Assertions.assertEquals(10, page.size());
        Assertions.assertEquals(TOTAL_MESSAGES - page.size() + 1,
            page.get(0).getSequence());
        Assertions.assertEquals(TOTAL_MESSAGES,
            page.get(page.size() - 1).getSequence());
    }

    private static long settledHeap() throws InterruptedException {
        Runtime runtime = Runtime.getRuntime();
        for (int attempt = 0; attempt < 3; attempt++) {
            runtime.gc();
            Thread.sleep(50L);
        }
        return runtime.totalMemory() - runtime.freeMemory();
    }

    /** Appends and indexes a fixed batch; appendMessage indexes in the same transaction. */
    private static final class Writer implements Callable<Integer> {

        private final ConversationRepository repository;
        private final UUID conversationId;
        private final int writer;
        private final CountDownLatch gate;

        Writer(ConversationRepository value, UUID id, int index, CountDownLatch startGate) {
            this.repository = value;
            this.conversationId = id;
            this.writer = index;
            this.gate = startGate;
        }

        public Integer call() throws Exception {
            this.gate.await();
            for (int index = 0; index < MESSAGES_PER_WRITER; index++) {
                ChatMessage message = new ChatMessage();
                message.setConversationId(this.conversationId);
                message.setRole("user");
                message.setText("concurrency marker w" + this.writer + "m" + index + " payload");
                message.setCreatedAt(1000L + (this.writer * 1000L) + index);
                this.repository.appendMessage(message);
            }
            return Integer.valueOf(MESSAGES_PER_WRITER);
        }
    }

    private static final class Searcher implements Callable<Integer> {

        private final SearchService search;
        private final int searcher;
        private final CountDownLatch gate;

        Searcher(SearchService value, int index, CountDownLatch startGate) {
            this.search = value;
            this.searcher = index;
            this.gate = startGate;
        }

        public Integer call() throws Exception {
            this.gate.await();
            int rounds = 0;
            for (int index = 0; index < SEARCH_ROUNDS; index++) {
                SearchQuery query = new SearchQuery();
                query.setText("concurrency");
                query.setLimit(SEARCH_LIMIT);
                List<SearchHit> hits = this.search.search(query);
                Assertions.assertTrue(hits.size() <= SEARCH_LIMIT,
                    "searcher " + this.searcher + " exceeded the limit");
                for (int hit = 0; hit < hits.size(); hit++) {
                    Assertions.assertEquals("user", hits.get(hit).getRole());
                    Assertions.assertTrue(hits.get(hit).getSnippet().length() <= 200);
                    if (hit > 0) {
                        Assertions.assertNotEquals(hits.get(hit - 1).getMessageId(),
                            hits.get(hit).getMessageId());
                    }
                }
                rounds++;
            }
            return Integer.valueOf(rounds);
        }
    }
}
