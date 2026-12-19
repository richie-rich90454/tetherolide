package com.tetherolide.storage;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.domain.ConversationCollection;
import com.tetherolide.domain.MessagePart;
import com.tetherolide.usage.UsageRecord;
import java.text.Normalizer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Stores conversations, messages, and their incremental inverted index. */
public final class ConversationRepository {

    /** Terms shorter than this are neither indexed nor searched, on both paths. */
    static final int MIN_TERM_LENGTH = 2;

    /** Longest sidebar-search query read; anything past this is ignored. */
    static final int MAX_QUERY_CHARS = 400;

    /** Column limits from V10; metadata is truncated here so a write never fails on length. */
    static final int MAX_MODEL_ID_CHARS = 256;
    static final int MAX_PROVIDER_ACCOUNT_CHARS = 64;
    static final int MAX_FINISH_REASON_CHARS = 64;

    final Database database;
    private ConversationSearch search;
    private ConversationCollections collections;

    public ConversationRepository(Database database) {
        this.database = database;
    }

    private ConversationSearch search() {
        if (search == null) {
            search = new ConversationSearch(this);
        }
        return search;
    }

    private ConversationCollections collections() {
        if (collections == null) {
            collections = new ConversationCollections(this);
        }
        return collections;
    }

    public void saveCollection(ConversationCollection collection) {
        collections().saveCollection(collection);
    }

    public ConversationCollection findCollection(UUID id) {
        return collections().findCollection(id);
    }

    public List<ConversationCollection> listCollections(int limit, int offset) {
        return collections().listCollections(limit, offset);
    }

    public int countCollections() {
        return collections().countCollections();
    }

    public boolean renameCollection(UUID id, String name) {
        return collections().renameCollection(id, name);
    }

    public boolean deleteCollection(UUID id) {
        return collections().deleteCollection(id);
    }

    public boolean addToCollection(UUID collectionId, UUID conversationId) {
        return collections().addToCollection(collectionId, conversationId);
    }

    public boolean removeFromCollection(UUID collectionId, UUID conversationId) {
        return collections().removeFromCollection(collectionId, conversationId);
    }

    public List<Conversation> collectionConversations(UUID collectionId, int limit, int offset) {
        return collections().collectionConversations(collectionId, limit, offset);
    }

    public List<ConversationCollection> collectionsForConversation(UUID conversationId) {
        return collections().collectionsForConversation(conversationId);
    }

    public List<Conversation> searchConversations(int limit, int offset, String query,
                                                  Boolean pinned, Boolean archived,
                                                  UUID collectionId) {
        return search().searchConversations(limit, offset, query, pinned, archived, collectionId);
    }

    public int countSearchConversations(String query, Boolean pinned, Boolean archived,
                                        UUID collectionId) {
        return search().countSearchConversations(query, pinned, archived, collectionId);
    }

    public int searchCount(String query) {
        return search().searchCount(query);
    }

    public List<ChatMessage> search(String query, int limit, int offset) {
        return search().search(query, limit, offset);
    }

    public void indexMessage(ChatMessage message) {
        search().indexMessage(message);
    }

    /**
     * Acquires the database's single-writer lock for code in other packages.
     *
     * <p>The lock is reentrant, so a caller may hold it around a block that also
     * creates a {@link WriteTransaction}. Callers must release it in a finally block.</p>
     */
    public static void acquireWriterLock(Database database) {
        database.lockWriter();
    }

    /** Releases one hold acquired by {@link #acquireWriterLock(Database)}. */
    public static void releaseWriterLock(Database database) {
        database.unlockWriter();
    }

    public void save(Conversation conversation) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "MERGE INTO conversations (id, mode, title, created_at, updated_at, pinned, "
                    + "archived, metadata_json) KEY(id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(conversation.getId()));
                statement.setString(2, conversation.getMode());
                statement.setString(3, conversation.getTitle());
                statement.setLong(4, conversation.getCreatedAt());
                statement.setLong(5, conversation.getUpdatedAt());
                statement.setBoolean(6, conversation.isPinned());
                statement.setBoolean(7, conversation.isArchived());
                statement.setString(8, conversation.getMetadataJson());
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not save conversation " + conversation.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public Conversation find(UUID id) {
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, mode, title, created_at, updated_at, pinned, archived, metadata_json "
                    + "FROM conversations WHERE id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return this.readConversation(result);
                }
            } finally {
                statement.close();
            }
            return null; // why: no row means no conversation
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read conversation " + id, error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    public List<Conversation> list(int limit, int offset) {
        ArrayList<Conversation> conversations = new ArrayList<Conversation>();
        if (limit <= 0) {
            return conversations;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, mode, title, created_at, updated_at, pinned, archived, metadata_json "
                    + "FROM conversations ORDER BY pinned DESC, updated_at DESC, id "
                    + "LIMIT ? OFFSET ?");
            try {
                statement.setInt(1, limit);
                statement.setInt(2, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    conversations.add(this.readConversation(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list conversations", error);
        } finally {
            this.closeQuietly(connection);
        }
        return conversations;
    }

    /**
     * Pages conversations with optional title search and lifecycle filters.
     *
     * <p>A null {@code pinned} or {@code archived} value means "any"; a non-null value
     * restricts the page to that flag. Filters run in SQL so paging still reaches rows
     * beyond the first page.</p>
     */
    public List<Conversation> list(int limit, int offset, String query,
                                   Boolean pinned, Boolean archived) {
        ArrayList<Conversation> conversations = new ArrayList<Conversation>();
        if (limit <= 0) {
            return conversations;
        }
        StringBuilder sql = new StringBuilder(
            "SELECT id, mode, title, created_at, updated_at, pinned, archived, metadata_json "
            + "FROM conversations WHERE 1 = 1");
        boolean hasQuery = query != null && query.trim().length() > 0;
        if (hasQuery) {
            sql.append(" AND LOWER(title) LIKE ?");
        }
        if (pinned != null) {
            sql.append(" AND pinned = ?");
        }
        if (archived != null) {
            sql.append(" AND archived = ?");
        }
        sql.append(" ORDER BY pinned DESC, updated_at DESC, id LIMIT ? OFFSET ?");
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection, sql.toString());
            try {
                int parameter = 1;
                if (hasQuery) {
                    statement.setString(parameter++,
                        "%" + query.trim().toLowerCase(Locale.ROOT) + "%");
                }
                if (pinned != null) {
                    statement.setBoolean(parameter++, pinned.booleanValue());
                }
                if (archived != null) {
                    statement.setBoolean(parameter++, archived.booleanValue());
                }
                statement.setInt(parameter++, limit);
                statement.setInt(parameter, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    conversations.add(this.readConversation(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list conversations", error);
        } finally {
            this.closeQuietly(connection);
        }
        return conversations;
    }

    /** Replaces the stored typed parts of one message in a single transaction. */
    public void saveParts(UUID messageId, List<MessagePart> parts) {
        if (messageId == null) {
            throw new IllegalArgumentException("Message id is required");
        }
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            Connection connection = transaction.connection();
            this.executeWithId(connection,
                    "DELETE FROM message_parts WHERE message_id = ?", messageId);
            PreparedStatement insert = JdbcSupport.prepare(connection,
                    "MERGE INTO message_parts (id, message_id, part_index, part_type, payload_json) "
                    + "KEY(id) VALUES (?, ?, ?, ?, ?)");
            try {
                for (int index = 0; index < parts.size(); index++) {
                    MessagePart part = parts.get(index);
                    insert.setBytes(1, StorageIds.toBytes(UUID.randomUUID()));
                    insert.setBytes(2, StorageIds.toBytes(messageId));
                    insert.setInt(3, index);
                    insert.setString(4, part.getType());
                    insert.setString(5, part.getPayloadJson());
                    insert.executeUpdate();
                }
            } finally {
                insert.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not save parts for " + messageId, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public List<MessagePart> parts(UUID messageId) {
        ArrayList<MessagePart> parts = new ArrayList<MessagePart>();
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT part_index, part_type, payload_json FROM message_parts "
                    + "WHERE message_id = ? ORDER BY part_index");
            try {
                statement.setBytes(1, StorageIds.toBytes(messageId));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    MessagePart part = new MessagePart();
                    part.setIndex(result.getInt(1));
                    part.setType(result.getString(2));
                    part.setPayloadJson(result.getString(3));
                    parts.add(part);
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read parts for " + messageId, error);
        } finally {
            this.closeQuietly(connection);
        }
        return parts;
    }


    public void delete(UUID id) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            Connection connection = transaction.connection();
            // Why: terms are shared, so collect only the ones this conversation uses
            // before the documents (and their cascading postings) disappear.
            List<byte[]> affectedTerms = this.termsForConversation(connection, id);
            this.executeWithId(connection,
                    "DELETE FROM message_attachments WHERE message_id IN "
                    + "(SELECT id FROM messages WHERE conversation_id = ?)", id);
            this.executeWithId(connection,
                    "DELETE FROM search_documents WHERE conversation_id = ?", id);
            this.executeWithId(connection, "DELETE FROM conversations WHERE id = ?", id);
            this.deleteUnreferencedTerms(connection, affectedTerms);
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not delete conversation " + id, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    /** Returns the distinct term ids posted by documents of one conversation. */
    private List<byte[]> termsForConversation(Connection connection, UUID conversationId)
            throws SQLException {
        ArrayList<byte[]> termIds = new ArrayList<byte[]>();
        PreparedStatement statement = JdbcSupport.prepare(connection,
                "SELECT DISTINCT p.term_id FROM search_postings p "
                + "JOIN search_documents d ON d.id = p.document_id "
                + "WHERE d.conversation_id = ?");
        try {
            statement.setBytes(1, StorageIds.toBytes(conversationId));
            ResultSet result = statement.executeQuery();
            while (result.next()) {
                termIds.add(result.getBytes(1));
            }
        } finally {
            statement.close();
        }
        return termIds;
    }

    /**
     * Deletes terms that no posting references any more.
     *
     * <p>Only the terms touched by the removed documents are examined, so the cost
     * is proportional to the affected terms rather than to the whole dictionary.</p>
     */
    private void deleteUnreferencedTerms(Connection connection, List<byte[]> termIds)
            throws SQLException {
        if (termIds.size() == 0) {
            return;
        }
        PreparedStatement statement = JdbcSupport.prepare(connection,
                "DELETE FROM search_terms WHERE id = ? "
                + "AND NOT EXISTS (SELECT 1 FROM search_postings WHERE term_id = ?)");
        try {
            for (int index = 0; index < termIds.size(); index++) {
                statement.setBytes(1, termIds.get(index));
                statement.setBytes(2, termIds.get(index));
                statement.executeUpdate();
            }
        } finally {
            statement.close();
        }
    }

    public void appendMessage(ChatMessage message) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            Connection connection = transaction.connection();

            long nextSequence = 1;
            PreparedStatement lookup = JdbcSupport.prepare(connection,
                    "SELECT COALESCE(MAX(sequence_no), 0) + 1 FROM messages WHERE conversation_id = ?");
            try {
                lookup.setBytes(1, StorageIds.toBytes(message.getConversationId()));
                ResultSet result = lookup.executeQuery();
                if (result.next()) {
                    nextSequence = result.getLong(1);
                }
            } finally {
                lookup.close();
            }
            message.setSequence(nextSequence);

            PreparedStatement insert = JdbcSupport.prepare(connection,
                    "MERGE INTO messages (id, conversation_id, sequence_no, parent_message_id, role, "
                    + "text, content_version, content_json, created_at, model_id, provider_account_id, "
                    + "prompt_tokens, completion_tokens, cached_tokens, latency_millis, finish_reason) "
                    + "KEY(id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
            try {
                insert.setBytes(1, StorageIds.toBytes(message.getId()));
                insert.setBytes(2, StorageIds.toBytes(message.getConversationId()));
                insert.setLong(3, message.getSequence());
                insert.setBytes(4, StorageIds.toBytes(message.getParentMessageId()));
                insert.setString(5, message.getRole());
                insert.setString(6, message.getText());
                insert.setInt(7, message.getContentVersion());
                insert.setString(8, message.getContentJson());
                insert.setLong(9, message.getCreatedAt());
                this.bindMetadata(insert, 10, message);
                insert.executeUpdate();
            } finally {
                insert.close();
            }

            this.executeWithLong(connection,
                    "UPDATE conversations SET updated_at = ? WHERE id = ?",
                    message.getCreatedAt(), StorageIds.toBytes(message.getConversationId()));

            search().index(connection, message);
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not append message " + message.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    /** Appends a whole batch in one transaction so only one commit reaches disk. */
    public int appendMessages(List<ChatMessage> messages) {
        if (messages == null || messages.size() == 0) {
            return 0;
        }
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            Connection connection = transaction.connection();
            HashMap<UUID, Long> nextSequences = this.loadNextSequences(connection, messages);
            ConversationSearch.BatchWriter writer =
                new ConversationSearch.BatchWriter(connection);
            try {
                for (int index = 0; index < messages.size(); index++) {
                    ChatMessage message = messages.get(index);
                    UUID conversationId = message.getConversationId();
                    Long current = nextSequences.get(conversationId);
                    long sequence = current == null ? 1L : current.longValue();
                    nextSequences.put(conversationId, Long.valueOf(sequence + 1L));
                    message.setSequence(sequence);
                    byte[] documentId = StorageIds.toBytes(message.getId());
                    writer.addMessage(message, sequence);
                    writer.touchConversation(message);
                    writer.removePostings(documentId);
                    writer.mergeDocument(message, documentId);
                    List<ConversationSearch.IndexTerm> terms =
                        ConversationSearch.indexTokens(message.getText());
                    for (int termIndex = 0; termIndex < terms.size(); termIndex++) {
                        byte[] termId = writer.termId(terms.get(termIndex).getTerm());
                        writer.addPosting(termId, documentId,
                            terms.get(termIndex).getPosition());
                    }
                }
                writer.execute();
            } finally {
                writer.close();
            }
            transaction.commit();
            return messages.size();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not append " + messages.size() + " messages", error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    private HashMap<UUID, Long> loadNextSequences(Connection connection, List<ChatMessage> messages)
            throws SQLException {
        ArrayList<UUID> conversationIds = new ArrayList<UUID>();
        for (int index = 0; index < messages.size(); index++) {
            UUID conversationId = messages.get(index).getConversationId();
            if (!conversationIds.contains(conversationId)) {
                conversationIds.add(conversationId);
            }
        }
        StringBuilder placeholders = new StringBuilder();
        for (int index = 0; index < conversationIds.size(); index++) {
            if (index > 0) {
                placeholders.append(", ");
            }
            placeholders.append('?');
        }
        HashMap<UUID, Long> nextSequences = new HashMap<UUID, Long>();
        PreparedStatement lookup = JdbcSupport.prepare(connection,
                "SELECT conversation_id, COALESCE(MAX(sequence_no), 0) FROM messages "
                + "WHERE conversation_id IN (" + placeholders.toString() + ") "
                + "GROUP BY conversation_id");
        try {
            for (int index = 0; index < conversationIds.size(); index++) {
                lookup.setBytes(index + 1, StorageIds.toBytes(conversationIds.get(index)));
            }
            ResultSet result = lookup.executeQuery();
            while (result.next()) {
                UUID conversationId = StorageIds.fromBytes(result.getBytes(1));
                nextSequences.put(conversationId, Long.valueOf(result.getLong(2) + 1L));
            }
        } finally {
            lookup.close();
        }
        return nextSequences;
    }

    public List<ChatMessage> messages(UUID conversationId, int limit, long beforeSequence) {
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        if (limit <= 0) {
            return messages;
        }
        long boundary = beforeSequence;
        if (boundary <= 0) {
            boundary = Long.MAX_VALUE;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, conversation_id, sequence_no, parent_message_id, role, text, "
                    + "content_version, content_json, created_at, model_id, provider_account_id, "
                    + "prompt_tokens, completion_tokens, cached_tokens, latency_millis, finish_reason "
                    + "FROM messages "
                    + "WHERE conversation_id = ? AND sequence_no < ? "
                    + "ORDER BY sequence_no DESC LIMIT ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(conversationId));
                statement.setLong(2, boundary);
                statement.setInt(3, limit);
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    messages.add(this.readMessage(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read messages for " + conversationId, error);
        } finally {
            this.closeQuietly(connection);
        }
        Collections.reverse(messages);
        return messages;
    }

    /**
     * Returns at most {@code limit} persisted usage records newer than
     * {@code sinceMillis}, newest first.
     *
     * <p>Usage is folded into {@code agent_runs.metadata_json} by the agent
     * accounting, so this reads runs joined to their provider account for the
     * provider label. No schema index covers {@code created_at} alone, so the
     * statement is a bounded scan: {@code LIMIT} and the statement timeout keep
     * it off the FX thread-safe budget. A non-positive limit touches nothing.</p>
     */
    public List<UsageRecord> usageRecords(long sinceMillis, int limit) {
        ArrayList<UsageRecord> records = new ArrayList<UsageRecord>();
        if (limit <= 0) {
            return records;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT r.id, r.model_id, r.created_at, r.metadata_json, "
                    + "a.provider_id, a.display_name FROM agent_runs r "
                    + "LEFT JOIN provider_accounts a ON a.id = r.provider_account_id "
                    + "WHERE r.created_at >= ? ORDER BY r.created_at DESC, r.id LIMIT ?");
            try {
                statement.setLong(1, Math.max(sinceMillis, 0L));
                statement.setInt(2, limit);
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    UUID runId = StorageIds.fromBytes(result.getBytes(1));
                    records.add(UsageRecord.fromRun(
                        runId == null ? "" : runId.toString(),
                        result.getString(2), result.getString(5),
                        result.getString(6), result.getLong(3), result.getString(4)));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read persisted usage", error);
        } finally {
            this.closeQuietly(connection);
        }
        return records;
    }


    void executeWithId(Connection connection, String sql, UUID id) throws SQLException {
        PreparedStatement statement = JdbcSupport.prepare(connection, sql);
        try {
            statement.setBytes(1, StorageIds.toBytes(id));
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    void executeWithLong(Connection connection, String sql, long value, byte[] id)
            throws SQLException {
        PreparedStatement statement = JdbcSupport.prepare(connection, sql);
        try {
            statement.setLong(1, value);
            statement.setBytes(2, id);
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    Conversation readConversation(ResultSet result) throws SQLException {
        Conversation conversation = new Conversation();
        conversation.setId(StorageIds.fromBytes(result.getBytes("id")));
        conversation.setMode(result.getString("mode"));
        conversation.setTitle(result.getString("title"));
        conversation.setCreatedAt(result.getLong("created_at"));
        conversation.setUpdatedAt(result.getLong("updated_at"));
        conversation.setPinned(result.getBoolean("pinned"));
        conversation.setArchived(result.getBoolean("archived"));
        conversation.setMetadataJson(result.getString("metadata_json"));
        return conversation;
    }

    ChatMessage readMessage(ResultSet result) throws SQLException {
        ChatMessage message = new ChatMessage();
        message.setId(StorageIds.fromBytes(result.getBytes("id")));
        message.setConversationId(StorageIds.fromBytes(result.getBytes("conversation_id")));
        message.setSequence(result.getLong("sequence_no"));
        message.setParentMessageId(StorageIds.fromBytes(result.getBytes("parent_message_id")));
        message.setRole(result.getString("role"));
        message.setText(result.getString("text"));
        message.setContentVersion(result.getInt("content_version"));
        message.setContentJson(result.getString("content_json"));
        message.setCreatedAt(result.getLong("created_at"));
        message.setModelId(bounded(result.getString("model_id"), MAX_MODEL_ID_CHARS));
        message.setProviderAccountId(
            bounded(result.getString("provider_account_id"), MAX_PROVIDER_ACCOUNT_CHARS));
        message.setPromptTokens(result.getLong("prompt_tokens"));
        message.setCompletionTokens(result.getLong("completion_tokens"));
        message.setCachedTokens(result.getLong("cached_tokens"));
        message.setLatencyMillis(result.getLong("latency_millis"));
        message.setFinishReason(
            bounded(result.getString("finish_reason"), MAX_FINISH_REASON_CHARS));
        return message;
    }

    /** Binds the V10 metadata columns starting at {@code first}; null-safe and bounded. */
    private void bindMetadata(PreparedStatement statement, int first, ChatMessage message)
            throws SQLException {
        statement.setString(first, bounded(message.getModelId(), MAX_MODEL_ID_CHARS));
        statement.setString(first + 1,
            bounded(message.getProviderAccountId(), MAX_PROVIDER_ACCOUNT_CHARS));
        statement.setLong(first + 2, message.getPromptTokens());
        statement.setLong(first + 3, message.getCompletionTokens());
        statement.setLong(first + 4, message.getCachedTokens());
        statement.setLong(first + 5, message.getLatencyMillis());
        statement.setString(first + 6,
            bounded(message.getFinishReason(), MAX_FINISH_REASON_CHARS));
    }

    /** Keeps a metadata string inside its column: null reads as unknown, long values truncate. */
    static String bounded(String value, int maxChars) {
        if (value == null) {
            return "";
        }
        if (value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, maxChars);
    }

    void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original repository error.
            }
        }
    }

    static void closeQuietly(PreparedStatement statement) {
        if (statement != null) {
            try {
                statement.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original repository error.
            }
        }
    }
}
