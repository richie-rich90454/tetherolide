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

/** Verifies the bounded candidate set and that deferred text loading keeps results stable. */
public final class SearchServiceBoundsTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = SearchTestSupport.tempDirectory("tetherolide-search-bounds-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        SearchTestSupport.deleteTree(this.directory);
    }

    @Test
    public void candidateCapBoundsTheResultSet() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        for (int index = 0; index < 6; index++) {
            this.addMessage(conversation, "alpha", 1000L + index);
        }

        SearchService capped = new SearchService(this.database, 2);
        SearchQuery query = new SearchQuery();
        query.setText("alpha");
        query.setLimit(10);
        List<SearchHit> hits = capped.search(query);

        Assertions.assertEquals(2, hits.size());
    }

    @Test
    public void highCapKeepsRankingScoresAndSnippetsIdentical() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        this.addMessage(conversation, "alpha alpha beta", 1000L);
        this.addMessage(conversation, "alpha beta beta", 2000L);
        this.addMessage(conversation, "alpha beta", 3000L);
        this.addMessage(conversation, "beta beta beta", 4000L);

        SearchService normal = new SearchService(this.database);
        SearchService generous = new SearchService(this.database, 10000);
        SearchQuery query = new SearchQuery();
        query.setText("alpha beta");
        query.setLimit(3);
        List<SearchHit> expected = normal.search(query);
        List<SearchHit> actual = generous.search(query);

        Assertions.assertEquals(expected.size(), actual.size());
        for (int index = 0; index < expected.size(); index++) {
            Assertions.assertEquals(expected.get(index).getMessageId(),
                    actual.get(index).getMessageId());
            Assertions.assertEquals(expected.get(index).getScore(),
                    actual.get(index).getScore(), 0.0);
            Assertions.assertEquals(expected.get(index).getSnippet(),
                    actual.get(index).getSnippet());
        }
    }

    @Test
    public void snippetsBelongToTheReturnedPage() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        for (int index = 0; index < 5; index++) {
            this.addMessage(conversation, "alpha marker" + index, 1000L + index);
        }

        SearchService search = new SearchService(this.database);
        SearchQuery query = new SearchQuery();
        query.setText("alpha");
        query.setLimit(2);
        query.setOffset(2);
        List<SearchHit> page = search.search(query);

        Assertions.assertEquals(2, page.size());
        Assertions.assertTrue(page.get(0).getSnippet().contains("marker2"));
        Assertions.assertTrue(page.get(1).getSnippet().contains("marker1"));
    }

    private ChatMessage addMessage(Conversation conversation, String text, long createdAt) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setRole("user");
        message.setText(text);
        message.setCreatedAt(createdAt);
        this.conversations.appendMessage(message);
        return message;
    }
}
