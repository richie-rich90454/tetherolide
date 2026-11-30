package com.tetherolide.conversation.advanced;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import com.tetherolide.search.SearchService;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies that branching copies only the requested history prefix. */
public final class ConversationBrancherTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;
    private ConversationBrancher brancher;
    private SearchService search;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = AdvancedTestSupport.tempDirectory("tetherolide-branch-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
        this.brancher = new ConversationBrancher(this.database);
        this.search = new SearchService(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        AdvancedTestSupport.deleteTree(this.directory);
    }

    @Test
    public void branchKeepsPrefixAndRemapsParentLinks() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Source");
        ChatMessage first = AdvancedTestSupport.message(source, "one", 1000L);
        this.conversations.appendMessage(first);
        ChatMessage second = AdvancedTestSupport.message(source, "two", 2000L);
        second.setParentMessageId(first.getId());
        this.conversations.appendMessage(second);
        ChatMessage third = AdvancedTestSupport.message(source, "three", 3000L);
        third.setParentMessageId(second.getId());
        this.conversations.appendMessage(third);
        ChatMessage fourth = AdvancedTestSupport.message(source, "four", 4000L);
        fourth.setParentMessageId(third.getId());
        this.conversations.appendMessage(fourth);

        UUID branchId = this.brancher.branch(source.getId(), second.getId(), "Branch two");
        Assertions.assertNotEquals(source.getId(), branchId);
        Conversation branch = this.conversations.find(branchId);
        Assertions.assertNotNull(branch);
        Assertions.assertEquals("Branch two", branch.getTitle());
        Assertions.assertTrue(branch.getMetadataJson().contains(source.getId().toString()));

        List<ChatMessage> copied = this.conversations.messages(branchId, 10, 0);
        Assertions.assertEquals(2, copied.size());
        Assertions.assertEquals("one", copied.get(0).getText());
        Assertions.assertEquals("two", copied.get(1).getText());
        Assertions.assertEquals(1L, copied.get(0).getSequence());
        Assertions.assertEquals(2L, copied.get(1).getSequence());
        Assertions.assertNotEquals(first.getId(), copied.get(0).getId());
        Assertions.assertEquals(copied.get(0).getId(), copied.get(1).getParentMessageId());

        List<ChatMessage> original = this.conversations.messages(source.getId(), 10, 0);
        Assertions.assertEquals(4, original.size());
        Assertions.assertEquals(second.getId(), original.get(1).getId());
    }

    @Test
    public void branchCopiesAreSearchableButSkippedSuffixIsNot() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Branch search");
        ChatMessage first = AdvancedTestSupport.message(source, "branchneedle alpha", 1000L);
        this.conversations.appendMessage(first);
        ChatMessage second = AdvancedTestSupport.message(source, "skippedneedle beta", 2000L);
        this.conversations.appendMessage(second);

        UUID branchId = this.brancher.branch(source.getId(), first.getId(), "Branch search");
        SearchQuery query = new SearchQuery();
        query.setConversationId(branchId);
        query.setLimit(10);

        query.setText("branchneedle");
        List<SearchHit> hits = this.search.search(query);
        Assertions.assertEquals(1, hits.size());
        Assertions.assertEquals(this.conversations.messages(branchId, 10, 0).get(0).getId(),
                hits.get(0).getMessageId());

        query.setText("skippedneedle");
        Assertions.assertEquals(0, this.search.search(query).size());
    }

    @Test
    public void branchCopiesKeepPositionalPostingsForPhraseSearch() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Phrase branch");
        ChatMessage first = AdvancedTestSupport.message(source,
            "alpha beta gamma", 1000L);
        this.conversations.appendMessage(first);

        UUID branchId = this.brancher.branch(source.getId(), first.getId(), "Phrase branch");
        SearchQuery query = new SearchQuery();
        query.setConversationId(branchId);
        query.setLimit(10);
        query.setText("\"alpha beta\"");

        List<SearchHit> hits = this.search.search(query);
        Assertions.assertEquals(1, hits.size(),
            "phrase postings in a branched message must retain token positions");
    }

    @Test
    public void branchCopiesNormalizeAccentedTermsForSearch() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Unicode branch");
        ChatMessage first = AdvancedTestSupport.message(source, "Café Blue Sky", 1000L);
        this.conversations.appendMessage(first);

        UUID branchId = this.brancher.branch(source.getId(), first.getId(), "Unicode branch");
        SearchQuery query = new SearchQuery();
        query.setConversationId(branchId);
        query.setLimit(10);
        query.setText("cafe");

        List<SearchHit> hits = this.search.search(query);
        Assertions.assertEquals(1, hits.size(),
            "indexed accents must fold to the same term as the query");
    }

    @Test
    public void foreignMessageIsRejected() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Source");
        this.conversations.appendMessage(AdvancedTestSupport.message(source, "one", 1000L));
        try {
            this.brancher.branch(source.getId(), UUID.randomUUID(), "Bad branch");
            Assertions.fail("A message outside the conversation should be rejected");
        } catch (IllegalArgumentException expected) {
            Assertions.assertTrue(expected.getMessage().contains("not in conversation"));
        }
    }
}
