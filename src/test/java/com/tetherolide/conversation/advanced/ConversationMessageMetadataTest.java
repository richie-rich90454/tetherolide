package com.tetherolide.conversation.advanced;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies that branch and export/import paths carry per-message inference metadata. */
public final class ConversationMessageMetadataTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;
    private ConversationBrancher brancher;
    private ConversationExporter exporter;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = AdvancedTestSupport.tempDirectory("tetherolide-metadata-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
        this.brancher = new ConversationBrancher(this.database);
        this.exporter = new ConversationExporter(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        AdvancedTestSupport.deleteTree(this.directory);
    }

    @Test
    public void branchCopiesEveryMetadataColumn() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Metadata branch");
        ChatMessage first = this.metadataMessage(source, "first", 1000L);
        this.conversations.appendMessage(first);
        ChatMessage second = AdvancedTestSupport.message(source, "second", 2000L);
        second.setParentMessageId(first.getId());
        this.conversations.appendMessage(second);

        UUID branchId = this.brancher.branch(source.getId(), first.getId(), "Branch");
        List<ChatMessage> copied = this.conversations.messages(branchId, 10, 0);

        Assertions.assertEquals(1, copied.size());
        this.assertMetadata(copied.get(0));
    }

    @Test
    public void exportImportRoundTripKeepsMetadata() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Metadata export");
        this.conversations.appendMessage(this.metadataMessage(source, "alpha", 1000L));

        String json = this.exporter.export(source.getId());
        UUID importedId = this.exporter.importConversation(json);

        List<ChatMessage> copied = this.conversations.messages(importedId, 10, 0);
        Assertions.assertEquals(1, copied.size());
        this.assertMetadata(copied.get(0));
    }

    @Test
    public void oldExportWithoutMetadataImportsDefaults() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Legacy export");
        this.conversations.appendMessage(AdvancedTestSupport.message(source, "legacy", 1000L));
        String json = this.exporter.export(source.getId());
        String legacy = this.removeMetadata(json);
        Assertions.assertFalse(legacy.contains("\"modelId\""));

        UUID importedId = this.exporter.importConversation(legacy);

        List<ChatMessage> copied = this.conversations.messages(importedId, 10, 0);
        Assertions.assertEquals(1, copied.size());
        ChatMessage message = copied.get(0);
        Assertions.assertEquals("", message.getModelId());
        Assertions.assertEquals("", message.getProviderAccountId());
        Assertions.assertEquals(0L, message.getPromptTokens());
        Assertions.assertEquals(0L, message.getCompletionTokens());
        Assertions.assertEquals(0L, message.getCachedTokens());
        Assertions.assertEquals(0L, message.getLatencyMillis());
        Assertions.assertEquals("", message.getFinishReason());
    }

    @Test
    public void importTruncatesOverlongMetadata() {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Bounded export");
        this.conversations.appendMessage(AdvancedTestSupport.message(source, "bounded", 1000L));
        String json = this.exporter.export(source.getId());
        json = json.replace("\"modelId\":\"\"", "\"modelId\":\"" + repeat('m', 300) + "\"");
        json = json.replace("\"providerAccountId\":\"\"",
                "\"providerAccountId\":\"" + repeat('p', 100) + "\"");
        json = json.replace("\"finishReason\":\"\"",
                "\"finishReason\":\"" + repeat('f', 100) + "\"");

        UUID importedId = this.exporter.importConversation(json);

        ChatMessage message = this.conversations.messages(importedId, 10, 0).get(0);
        Assertions.assertEquals(ConversationRows.MAX_MODEL_ID_CHARS, message.getModelId().length());
        Assertions.assertEquals(ConversationRows.MAX_PROVIDER_ACCOUNT_CHARS,
                message.getProviderAccountId().length());
        Assertions.assertEquals(ConversationRows.MAX_FINISH_REASON_CHARS,
                message.getFinishReason().length());
        Assertions.assertEquals(repeat('m', ConversationRows.MAX_MODEL_ID_CHARS),
                message.getModelId());
        Assertions.assertEquals(repeat('p', ConversationRows.MAX_PROVIDER_ACCOUNT_CHARS),
                message.getProviderAccountId());
        Assertions.assertEquals(repeat('f', ConversationRows.MAX_FINISH_REASON_CHARS),
                message.getFinishReason());
    }

    private ChatMessage metadataMessage(Conversation conversation, String text, long createdAt) {
        ChatMessage message = AdvancedTestSupport.message(conversation, text, createdAt);
        message.setModelId("model-alpha");
        message.setProviderAccountId("account-17");
        message.setPromptTokens(11L);
        message.setCompletionTokens(7L);
        message.setCachedTokens(3L);
        message.setLatencyMillis(250L);
        message.setFinishReason("stop");
        return message;
    }

    private void assertMetadata(ChatMessage message) {
        Assertions.assertEquals("model-alpha", message.getModelId());
        Assertions.assertEquals("account-17", message.getProviderAccountId());
        Assertions.assertEquals(11L, message.getPromptTokens());
        Assertions.assertEquals(7L, message.getCompletionTokens());
        Assertions.assertEquals(3L, message.getCachedTokens());
        Assertions.assertEquals(250L, message.getLatencyMillis());
        Assertions.assertEquals("stop", message.getFinishReason());
    }

    private String removeMetadata(String json) {
        int start = json.indexOf(",\"modelId\"");
        int end = json.indexOf(",\"parts\"", start);
        Assertions.assertTrue(start >= 0 && end > start, "metadata fields should be present");
        return json.substring(0, start) + json.substring(end);
    }

    private static String repeat(char value, int count) {
        StringBuilder result = new StringBuilder(count);
        for (int index = 0; index < count; index++) {
            result.append(value);
        }
        return result.toString();
    }
}
