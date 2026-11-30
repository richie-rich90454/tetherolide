package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import com.tetherolide.token.adapters.FixedCountSource;
import com.tetherolide.token.adapters.TokenizerAdapter;
import com.tetherolide.token.adapters.TokenizerRegistry;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies ranked, deduplicated, bounded retrieval through an injected source. */
public class ContextRetrieverTest {

    @Test
    public void retrievalRanksByScoreAndIsBounded() {
        ArrayList<SearchHit> hits = new ArrayList<SearchHit>();
        hits.add(hit("weak memory", 0.1, 1000L));
        hits.add(hit("strong memory", 0.9, 2000L));
        hits.add(hit("middle memory", 0.5, 3000L));
        FakeHistorySearch source = new FakeHistorySearch(hits);
        ContextRetriever retriever = new ContextRetriever(source, 2, 512, null);

        List<RetrievedItem> items = retriever.retrieve("recall this", null);

        Assertions.assertEquals(2, items.size());
        Assertions.assertEquals("strong memory", items.get(0).getText());
        Assertions.assertEquals(0.9, items.get(0).getScore());
        Assertions.assertEquals("middle memory", items.get(1).getText());
        Assertions.assertEquals(0.5, items.get(1).getScore());
    }

    @Test
    public void retrievalDeduplicatesAgainstRecentWindow() {
        SearchHit duplicateId = hit("already shown", 0.9, 1000L);
        SearchHit duplicateText = hit("same words", 0.7, 2000L);
        SearchHit fresh = hit("fresh fact", 0.5, 3000L);
        ArrayList<SearchHit> hits = new ArrayList<SearchHit>();
        hits.add(duplicateId);
        hits.add(duplicateText);
        hits.add(fresh);

        ArrayList<ChatMessage> recent = new ArrayList<ChatMessage>();
        ChatMessage shown = new ChatMessage();
        shown.setId(duplicateId.getMessageId());
        shown.setText("other text");
        recent.add(shown);
        ChatMessage sameWords = new ChatMessage();
        sameWords.setText("same words");
        recent.add(sameWords);

        ContextRetriever retriever = new ContextRetriever(new FakeHistorySearch(hits), 5, 512, null);
        List<RetrievedItem> items = retriever.retrieve("recall this", recent);

        Assertions.assertEquals(1, items.size());
        Assertions.assertEquals("fresh fact", items.get(0).getText());
    }

    @Test
    public void retrievalRespectsTokenCap() {
        ArrayList<SearchHit> hits = new ArrayList<SearchHit>();
        for (int index = 0; index < 6; index++) {
            hits.add(hit("memory " + index, 1.0 - (index * 0.1), 1000L + index));
        }
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(4));
        TokenizerAdapter adapter = registry.adapterFor("gpt-4o");
        ContextRetriever retriever = new ContextRetriever(new FakeHistorySearch(hits), 5, 8, adapter);

        List<RetrievedItem> items = retriever.retrieve("recall this", null);

        Assertions.assertEquals(2, items.size());
    }

    @Test
    public void queryCarriesCurrentInputAndEmptyInputReturnsNothing() {
        FakeHistorySearch source = new FakeHistorySearch(new ArrayList<SearchHit>());
        ContextRetriever retriever = new ContextRetriever(source, 5, 512, null);

        Assertions.assertEquals(0, retriever.retrieve("", null).size());
        Assertions.assertEquals(0, retriever.retrieve("recall this", null).size());
        Assertions.assertEquals("recall this", source.lastQuery().getText());
        Assertions.assertTrue(source.lastQuery().getLimit() > 0);
    }

    private static SearchHit hit(String text, double score, long createdAt) {
        SearchHit hit = new SearchHit();
        hit.setMessageId(UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8)));
        hit.setRole("user");
        hit.setSnippet(text);
        hit.setScore(score);
        hit.setCreatedAt(createdAt);
        return hit;
    }

    private static final class FakeHistorySearch implements ContextRetriever.HistorySearch {
        private final List<SearchHit> hits;
        private SearchQuery lastQuery;

        FakeHistorySearch(List<SearchHit> hitsValue) {
            this.hits = hitsValue;
            this.lastQuery = null;
        }

        public List<SearchHit> find(SearchQuery query) {
            this.lastQuery = query;
            return this.hits;
        }

        SearchQuery lastQuery() {
            return this.lastQuery;
        }
    }
}
