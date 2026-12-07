package com.tetherolide.storage;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Round-trips V10 message metadata through the database, including old and oversized rows. */
public final class MessageMetadataPersistenceTest {

    private Path directory;
    private Database database;
    private ConversationRepository repository;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-message-metadata-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.repository = new ConversationRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void everyMetadataFieldSurvivesARoundTrip() {
        UUID conversationId = this.createConversation();
        ChatMessage message = this.message(conversationId);
        message.setModelId("model-1");
        message.setProviderAccountId("account-1");
        message.setPromptTokens(11L);
        message.setCompletionTokens(22L);
        message.setCachedTokens(33L);
        message.setLatencyMillis(44L);
        message.setFinishReason("stop");
        this.repository.appendMessage(message);

        ChatMessage loaded = this.loadOne(conversationId);
        Assertions.assertEquals("model-1", loaded.getModelId());
        Assertions.assertEquals("account-1", loaded.getProviderAccountId());
        Assertions.assertEquals(11L, loaded.getPromptTokens());
        Assertions.assertEquals(22L, loaded.getCompletionTokens());
        Assertions.assertEquals(33L, loaded.getCachedTokens());
        Assertions.assertEquals(44L, loaded.getLatencyMillis());
        Assertions.assertEquals("stop", loaded.getFinishReason());
    }

    @Test
    public void unknownMetadataStaysUnknown() {
        UUID conversationId = this.createConversation();
        this.repository.appendMessage(this.message(conversationId));

        ChatMessage loaded = this.loadOne(conversationId);
        Assertions.assertEquals("", loaded.getModelId());
        Assertions.assertEquals("", loaded.getProviderAccountId());
        Assertions.assertEquals(0L, loaded.getPromptTokens());
        Assertions.assertEquals(0L, loaded.getCompletionTokens());
        Assertions.assertEquals(0L, loaded.getCachedTokens());
        Assertions.assertEquals(0L, loaded.getLatencyMillis());
        Assertions.assertEquals("", loaded.getFinishReason());
    }

    @Test
    public void nullMetadataIsStoredAsUnknown() {
        UUID conversationId = this.createConversation();
        ChatMessage message = this.message(conversationId);
        message.setModelId(null);
        message.setProviderAccountId(null);
        message.setFinishReason(null);
        this.repository.appendMessage(message);

        ChatMessage loaded = this.loadOne(conversationId);
        Assertions.assertEquals("", loaded.getModelId());
        Assertions.assertEquals("", loaded.getProviderAccountId());
        Assertions.assertEquals("", loaded.getFinishReason());
    }

    @Test
    public void oldRowsWithoutMetadataLoadWithDefaults() throws Exception {
        UUID conversationId = this.createConversation();
        UUID messageId = UUID.randomUUID();
        Connection connection = this.database.connection();
        try {
            PreparedStatement insert = JdbcSupport.prepare(connection,
                "INSERT INTO messages (id, conversation_id, sequence_no, parent_message_id, role, "
                + "text, content_version, content_json, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)");
            try {
                insert.setBytes(1, StorageIds.toBytes(messageId));
                insert.setBytes(2, StorageIds.toBytes(conversationId));
                insert.setLong(3, 1L);
                insert.setBytes(4, null);
                insert.setString(5, "assistant");
                insert.setString(6, "legacy answer");
                insert.setInt(7, 1);
                insert.setString(8, "{}");
                insert.setLong(9, 123456789L);
                insert.executeUpdate();
            } finally {
                insert.close();
            }
        } finally {
            connection.close();
        }

        ChatMessage loaded = this.loadOne(conversationId);
        Assertions.assertEquals("legacy answer", loaded.getText());
        Assertions.assertEquals("", loaded.getModelId());
        Assertions.assertEquals("", loaded.getProviderAccountId());
        Assertions.assertEquals(0L, loaded.getPromptTokens());
        Assertions.assertEquals(0L, loaded.getCompletionTokens());
        Assertions.assertEquals(0L, loaded.getCachedTokens());
        Assertions.assertEquals(0L, loaded.getLatencyMillis());
        Assertions.assertEquals("", loaded.getFinishReason());
    }

    @Test
    public void metadataIsBoundedToItsColumns() {
        UUID conversationId = this.createConversation();
        ChatMessage message = this.message(conversationId);
        message.setModelId(repeat('m', 400));
        message.setProviderAccountId(repeat('a', 200));
        message.setFinishReason(repeat('f', 200));
        this.repository.appendMessage(message);

        ChatMessage loaded = this.loadOne(conversationId);
        Assertions.assertEquals(256, loaded.getModelId().length());
        Assertions.assertEquals(64, loaded.getProviderAccountId().length());
        Assertions.assertEquals(64, loaded.getFinishReason().length());
    }

    @Test
    public void batchedAppendAlsoCarriesMetadata() {
        UUID conversationId = this.createConversation();
        ChatMessage message = this.message(conversationId);
        message.setModelId("batched-model");
        message.setPromptTokens(7L);
        this.repository.appendMessages(java.util.Collections.singletonList(message));

        ChatMessage loaded = this.loadOne(conversationId);
        Assertions.assertEquals("batched-model", loaded.getModelId());
        Assertions.assertEquals(7L, loaded.getPromptTokens());
    }

    private UUID createConversation() {
        Conversation conversation = new Conversation();
        this.repository.save(conversation);
        return conversation.getId();
    }

    private ChatMessage message(UUID conversationId) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversationId);
        message.setRole("assistant");
        message.setText("answer");
        return message;
    }

    private ChatMessage loadOne(UUID conversationId) {
        List<ChatMessage> messages = this.repository.messages(conversationId, 10, Long.MAX_VALUE);
        Assertions.assertEquals(1, messages.size());
        return messages.get(0);
    }

    private static String repeat(char value, int count) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < count; index++) {
            builder.append(value);
        }
        return builder.toString();
    }
}
