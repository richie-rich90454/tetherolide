package com.tetherolide.search;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies indexed indexing, boolean queries, ranking, pagination, and filters. */
public final class SearchServiceTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;
    private IndexUpdater updater;
    private SearchService search;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = SearchTestSupport.tempDirectory("tetherolide-search-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
        this.updater = new IndexUpdater(this.database);
        this.search = new SearchService(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        SearchTestSupport.deleteTree(this.directory);
    }

    @Test
    public void indexingProducesSearchableHitsWithMetadata() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        ChatMessage message = this.addMessage(conversation, "The quick brown fox jumps", "user", 1000L);

        SearchQuery query = new SearchQuery();
        query.setText("quick");
        query.setLimit(10);
        List<SearchHit> hits = this.search.search(query);

        Assertions.assertEquals(1, hits.size());
        SearchHit hit = hits.get(0);
        Assertions.assertEquals(message.getId(), hit.getMessageId());
        Assertions.assertEquals(conversation.getId(), hit.getConversationId());
        Assertions.assertEquals("user", hit.getRole());
        Assertions.assertEquals(1000L, hit.getCreatedAt());
        Assertions.assertTrue(hit.getScore() > 0.0);
        Assertions.assertTrue(hit.getSnippet().length() > 0);
    }

    @Test
    public void andAndOrModesSelectDifferentCandidateSets() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        ChatMessage first = this.addMessage(conversation, "alpha beta", "user", 1000L);
        this.addMessage(conversation, "alpha gamma", "user", 2000L);
        this.addMessage(conversation, "beta gamma", "user", 3000L);

        SearchQuery andQuery = new SearchQuery();
        andQuery.setText("alpha beta");
        andQuery.setAllTermsRequired(true);
        andQuery.setLimit(10);
        List<SearchHit> andHits = this.search.search(andQuery);
        Assertions.assertEquals(1, andHits.size());
        Assertions.assertEquals(first.getId(), andHits.get(0).getMessageId());

        SearchQuery orQuery = new SearchQuery();
        orQuery.setText("alpha beta");
        orQuery.setAllTermsRequired(false);
        orQuery.setLimit(10);
        List<SearchHit> orHits = this.search.search(orQuery);
        Assertions.assertEquals(3, orHits.size());
    }

    @Test
    public void diacriticsAndCaseDoNotAffectMatching() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        this.addMessage(conversation, "Café résumé naïve", "user", 1000L);

        SearchQuery query = new SearchQuery();
        query.setText("cafe resume");
        query.setLimit(10);
        Assertions.assertEquals(1, this.search.search(query).size());

        query.setText("CAFÉ");
        Assertions.assertEquals(1, this.search.search(query).size());

        query.setText("naive");
        Assertions.assertEquals(1, this.search.search(query).size());
    }

    @Test
    public void rankingUsesTermFrequencyAndInverseDocumentFrequency() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        ChatMessage first = this.addMessage(conversation, "alpha alpha beta", "user", 1000L);
        ChatMessage second = this.addMessage(conversation, "alpha beta beta", "user", 2000L);
        ChatMessage third = this.addMessage(conversation, "alpha beta", "user", 3000L);
        this.addMessage(conversation, "beta beta beta beta", "user", 4000L);

        SearchQuery query = new SearchQuery();
        query.setText("alpha beta");
        query.setLimit(10);
        List<SearchHit> hits = this.search.search(query);

        Assertions.assertEquals(3, hits.size());
        Assertions.assertEquals(first.getId(), hits.get(0).getMessageId());
        Assertions.assertEquals(second.getId(), hits.get(1).getMessageId());
        Assertions.assertEquals(third.getId(), hits.get(2).getMessageId());
        Assertions.assertTrue(hits.get(0).getScore() > hits.get(1).getScore());
        Assertions.assertTrue(hits.get(1).getScore() > hits.get(2).getScore());
    }

    @Test
    public void paginationReturnsStableDisjointPages() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        for (int index = 0; index < 5; index++) {
            this.addMessage(conversation, "alpha", "user", 1000L + (index * 1000L));
        }

        SearchQuery query = new SearchQuery();
        query.setText("alpha");
        query.setLimit(2);

        query.setOffset(0);
        List<SearchHit> firstPage = this.search.search(query);
        Assertions.assertEquals(2, firstPage.size());
        Assertions.assertEquals(5000L, firstPage.get(0).getCreatedAt());
        Assertions.assertEquals(4000L, firstPage.get(1).getCreatedAt());

        query.setOffset(2);
        List<SearchHit> secondPage = this.search.search(query);
        Assertions.assertEquals(2, secondPage.size());
        Assertions.assertEquals(3000L, secondPage.get(0).getCreatedAt());

        query.setOffset(4);
        List<SearchHit> thirdPage = this.search.search(query);
        Assertions.assertEquals(1, thirdPage.size());
        Assertions.assertEquals(1000L, thirdPage.get(0).getCreatedAt());
        Assertions.assertNotEquals(firstPage.get(0).getMessageId(), secondPage.get(0).getMessageId());
    }

    @Test
    public void incrementalUpdateRemovesStalePostings() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        ChatMessage message = this.addMessage(conversation, "alpha beta", "user", 1000L);

        SearchQuery query = new SearchQuery();
        query.setLimit(10);
        query.setText("alpha");
        Assertions.assertEquals(1, this.search.search(query).size());
        query.setText("beta");
        Assertions.assertEquals(1, this.search.search(query).size());

        message.setText("alpha gamma");
        this.updater.reindex(message);

        query.setText("alpha");
        Assertions.assertEquals(1, this.search.search(query).size());
        query.setText("beta");
        Assertions.assertEquals(0, this.search.search(query).size());
        query.setText("gamma");
        Assertions.assertEquals(1, this.search.search(query).size());
    }

    @Test
    public void quotedPhrasesRequireAdjacentTermsInOrder() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        ChatMessage first = this.addMessage(conversation, "alpha beta gamma", "user", 1000L);
        this.addMessage(conversation, "alpha gamma beta", "user", 2000L);

        SearchQuery query = new SearchQuery();
        query.setText("\"alpha beta\"");
        query.setLimit(10);
        List<SearchHit> hits = this.search.search(query);
        Assertions.assertEquals(1, hits.size());
        Assertions.assertEquals(first.getId(), hits.get(0).getMessageId());
    }

    @Test
    public void conversationRoleAndTimeFiltersAreApplied() {
        Conversation firstConversation = new Conversation();
        Conversation secondConversation = new Conversation();
        this.conversations.save(firstConversation);
        this.conversations.save(secondConversation);
        this.addMessage(firstConversation, "alpha", "user", 1000L);
        this.addMessage(firstConversation, "alpha", "assistant", 2000L);
        this.addMessage(secondConversation, "alpha", "user", 3000L);

        SearchQuery query = new SearchQuery();
        query.setText("alpha");
        query.setLimit(10);
        query.setConversationId(firstConversation.getId());
        Assertions.assertEquals(2, this.search.search(query).size());

        query.setConversationId(null);
        query.setRole("assistant");
        Assertions.assertEquals(1, this.search.search(query).size());

        query.setRole(null);
        query.setFromTime(2000L);
        query.setToTime(2000L);
        Assertions.assertEquals(1, this.search.search(query).size());
    }

    @Test
    public void snippetsStayWithinTheLengthBudget() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < 60; index++) {
            text.append("filler ");
        }
        text.append("needle tail");
        this.addMessage(conversation, text.toString(), "user", 1000L);

        SearchQuery query = new SearchQuery();
        query.setText("needle");
        query.setLimit(10);
        List<SearchHit> hits = this.search.search(query);

        Assertions.assertEquals(1, hits.size());
        Assertions.assertTrue(hits.get(0).getSnippet().length() <= 200);
        Assertions.assertTrue(hits.get(0).getSnippet().contains("needle"));
    }

    private ChatMessage addMessage(Conversation conversation, String text, String role,
            long createdAt) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setRole(role);
        message.setText(text);
        message.setCreatedAt(createdAt);
        this.conversations.appendMessage(message);
        this.updater.reindex(message);
        return message;
    }
}
