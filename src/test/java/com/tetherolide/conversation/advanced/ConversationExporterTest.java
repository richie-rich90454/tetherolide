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

/** Verifies export, import, and duplicate-import behavior. */
public final class ConversationExporterTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;
    private ConversationExporter exporter;
    private SearchService search;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = AdvancedTestSupport.tempDirectory("tetherolide-export-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
        this.exporter = new ConversationExporter(this.database);
        this.search = new SearchService(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        AdvancedTestSupport.deleteTree(this.directory);
    }

    @Test
    public void roundTripPreservesMetadataAndOrderedMessages() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Original");
        source.setPinned(true);
        this.conversations.save(source);
        ChatMessage first = AdvancedTestSupport.message(source, "alpha beta", 1000L);
        this.conversations.appendMessage(first);
        ChatMessage second = AdvancedTestSupport.message(source, "beta gamma", 2000L);
        second.setParentMessageId(first.getId());
        this.conversations.appendMessage(second);

        String json = this.exporter.export(source.getId());
        Assertions.assertTrue(json.contains("\"version\":1"));
        Assertions.assertTrue(json.contains("Original"));

        UUID importedId = this.exporter.importConversation(json);
        Assertions.assertNotEquals(source.getId(), importedId);
        Conversation imported = this.conversations.find(importedId);
        Assertions.assertNotNull(imported);
        Assertions.assertEquals("Original", imported.getTitle());
        Assertions.assertTrue(imported.isPinned());
        Assertions.assertTrue(imported.getMetadataJson().contains("sourceHash"));

        List<ChatMessage> copied = this.conversations.messages(importedId, 10, 0);
        Assertions.assertEquals(2, copied.size());
        Assertions.assertEquals("alpha beta", copied.get(0).getText());
        Assertions.assertEquals("beta gamma", copied.get(1).getText());
        Assertions.assertEquals(1000L, copied.get(0).getCreatedAt());
        Assertions.assertNotEquals(first.getId(), copied.get(0).getId());
        Assertions.assertEquals(copied.get(0).getId(), copied.get(1).getParentMessageId());
    }

    @Test
    public void duplicateImportDoesNotCreateAnotherConversation() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Duplicate test");
        this.conversations.appendMessage(
                AdvancedTestSupport.message(source, "repeatable alpha", 1000L));
        String json = this.exporter.export(source.getId());

        UUID firstId = this.exporter.importConversation(json);
        int before = this.conversations.list(100, 0).size();
        SearchQuery query = new SearchQuery();
        query.setText("repeatable");
        query.setConversationId(firstId);
        query.setLimit(10);
        int firstHits = this.search.search(query).size();

        UUID secondId = this.exporter.importConversation(json);

        Assertions.assertEquals(firstId, secondId);
        Assertions.assertEquals(before, this.conversations.list(100, 0).size());
        Assertions.assertEquals(1, firstHits);
        Assertions.assertEquals(firstHits, this.search.search(query).size());
    }

    @Test
    public void importedMessagesProduceSearchHits() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Searchable import");
        this.conversations.appendMessage(
                AdvancedTestSupport.message(source, "importedneedle alpha", 1000L));
        String json = this.exporter.export(source.getId());

        UUID importedId = this.exporter.importConversation(json);
        SearchQuery query = new SearchQuery();
        query.setText("importedneedle");
        query.setConversationId(importedId);
        query.setLimit(10);
        List<SearchHit> hits = this.search.search(query);

        Assertions.assertEquals(1, hits.size());
        Assertions.assertEquals(importedId, hits.get(0).getConversationId());
        Assertions.assertEquals(this.conversations.messages(importedId, 10, 0).get(0).getId(),
                hits.get(0).getMessageId());
        Assertions.assertEquals(1000L, hits.get(0).getCreatedAt());
    }

    @Test
    public void invalidExportIsRejected() {
        try {
            this.exporter.importConversation("not json");
            Assertions.fail("Invalid JSON should be rejected");
        } catch (IllegalArgumentException expected) {
            Assertions.assertTrue(expected.getMessage().length() > 0);
        }
    }

    @Test
    public void missingConversationIsRejected() {
        try {
            this.exporter.export(UUID.randomUUID());
            Assertions.fail("Missing conversation should be rejected");
        } catch (IllegalArgumentException expected) {
            Assertions.assertTrue(expected.getMessage().contains("not found"));
        }
    }
}
