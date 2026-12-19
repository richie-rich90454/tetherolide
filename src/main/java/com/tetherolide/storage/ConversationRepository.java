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
    private static final int MIN_TERM_LENGTH = 2;

    /** Longest sidebar-search query read; anything past this is ignored. */
    private static final int MAX_QUERY_CHARS = 400;

    /** Column limits from V10; metadata is truncated here so a write never fails on length. */
    private static final int MAX_MODEL_ID_CHARS = 256;
    private static final int MAX_PROVIDER_ACCOUNT_CHARS = 64;
    private static final int MAX_FINISH_REASON_CHARS = 64;

    private final Database database;

    public ConversationRepository(Database database) {
        this.database = database;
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
            return null;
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

    /** Inserts or updates a collection by id; callers own the name uniqueness policy. */
    public void saveCollection(ConversationCollection collection) {
        collection.setUpdatedAt(System.currentTimeMillis());
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "MERGE INTO conversation_collections (id, name, metadata_json, created_at, "
                    + "updated_at) KEY(id) VALUES (?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(collection.getId()));
                statement.setString(2, collection.getName());
                statement.setString(3, collection.getMetadataJson());
                statement.setLong(4, collection.getCreatedAt());
                statement.setLong(5, collection.getUpdatedAt());
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not save collection "
                + collection.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public ConversationCollection findCollection(UUID id) {
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, name, metadata_json, created_at, updated_at "
                    + "FROM conversation_collections WHERE id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return this.readCollection(result);
                }
            } finally {
                statement.close();
            }
            return null;
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read collection " + id, error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    public List<ConversationCollection> listCollections(int limit, int offset) {
        ArrayList<ConversationCollection> collections =
            new ArrayList<ConversationCollection>();
        if (limit <= 0) {
            return collections;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, name, metadata_json, created_at, updated_at "
                    + "FROM conversation_collections ORDER BY name, id LIMIT ? OFFSET ?");
            try {
                statement.setInt(1, limit);
                statement.setInt(2, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    collections.add(this.readCollection(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list collections", error);
        } finally {
            this.closeQuietly(connection);
        }
        return collections;
    }

    public int countCollections() {
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT COUNT(*) FROM conversation_collections");
            try {
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return result.getInt(1);
                }
            } finally {
                statement.close();
            }
            return 0;
        } catch (SQLException error) {
            throw new IllegalStateException("Could not count collections", error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    public boolean renameCollection(UUID id, String name) {
        if (id == null || name == null || name.trim().length() == 0) {
            throw new IllegalArgumentException("Collection id and name are required");
        }
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "UPDATE conversation_collections SET name = ?, updated_at = ? WHERE id = ?");
            try {
                statement.setString(1, name.trim());
                statement.setLong(2, System.currentTimeMillis());
                statement.setBytes(3, StorageIds.toBytes(id));
                int updated = statement.executeUpdate();
                transaction.commit();
                return updated > 0;
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not rename collection " + id, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    /** Deletes the collection and its membership rows; member conversations survive. */
    public boolean deleteCollection(UUID id) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "DELETE FROM conversation_collections WHERE id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                int deleted = statement.executeUpdate();
                transaction.commit();
                return deleted > 0;
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not delete collection " + id, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public boolean addToCollection(UUID collectionId, UUID conversationId) {
        if (collectionId == null || conversationId == null) {
            throw new IllegalArgumentException("Collection and conversation ids are required");
        }
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "MERGE INTO conversation_collection_members "
                    + "(collection_id, conversation_id, added_at) KEY(collection_id, conversation_id) "
                    + "VALUES (?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(collectionId));
                statement.setBytes(2, StorageIds.toBytes(conversationId));
                statement.setLong(3, System.currentTimeMillis());
                statement.executeUpdate();
                transaction.commit();
                return true;
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not add conversation "
                + conversationId + " to collection " + collectionId, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public boolean removeFromCollection(UUID collectionId, UUID conversationId) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "DELETE FROM conversation_collection_members "
                    + "WHERE collection_id = ? AND conversation_id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(collectionId));
                statement.setBytes(2, StorageIds.toBytes(conversationId));
                int deleted = statement.executeUpdate();
                transaction.commit();
                return deleted > 0;
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not remove conversation "
                + conversationId + " from collection " + collectionId, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    public List<Conversation> collectionConversations(UUID collectionId, int limit, int offset) {
        ArrayList<Conversation> conversations = new ArrayList<Conversation>();
        if (limit <= 0) {
            return conversations;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT c.id, c.mode, c.title, c.created_at, c.updated_at, c.pinned, "
                    + "c.archived, c.metadata_json FROM conversations c "
                    + "JOIN conversation_collection_members m ON m.conversation_id = c.id "
                    + "WHERE m.collection_id = ? "
                    + "ORDER BY c.pinned DESC, c.updated_at DESC, c.id LIMIT ? OFFSET ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(collectionId));
                statement.setInt(2, limit);
                statement.setInt(3, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    conversations.add(this.readConversation(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list collection " + collectionId, error);
        } finally {
            this.closeQuietly(connection);
        }
        return conversations;
    }

    /**
     * Pages conversations matching a sidebar search.
     *
     * <p>A conversation matches when one of its message documents contains every
     * indexed query term, or its title contains every term. A blank query pages
     * like {@link #list(int, int, String, Boolean, Boolean)} or
     * {@link #collectionConversations(UUID, int, int)}. A query with no indexable
     * terms (for example one character) keeps the plain title-substring match.</p>
     */
    public List<Conversation> searchConversations(int limit, int offset, String query,
                                                  Boolean pinned, Boolean archived,
                                                  UUID collectionId) {
        ArrayList<Conversation> conversations = new ArrayList<Conversation>();
        if (limit <= 0) {
            return conversations;
        }
        String bounded = boundQuery(query);
        if (bounded.trim().length() == 0) {
            if (collectionId != null) {
                return this.collectionConversations(collectionId, limit, offset);
            }
            return this.list(limit, offset, null, pinned, archived);
        }
        List<String> terms = this.tokens(bounded);
        String sql = "SELECT c.id, c.mode, c.title, c.created_at, c.updated_at, c.pinned, "
                + "c.archived, c.metadata_json FROM conversations c"
                + this.conversationSearchWhere(terms, pinned, archived, collectionId)
                + " ORDER BY c.pinned DESC, c.updated_at DESC, c.id LIMIT ? OFFSET ?";
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection, sql);
            try {
                int parameter = this.bindConversationSearch(statement, terms,
                        bounded.trim().toLowerCase(Locale.ROOT), pinned, archived, collectionId);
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
            throw new IllegalStateException("Could not search conversations", error);
        } finally {
            this.closeQuietly(connection);
        }
        return conversations;
    }

    /** Counts the conversations {@link #searchConversations} would page. */
    public int countSearchConversations(String query, Boolean pinned, Boolean archived,
                                        UUID collectionId) {
        String bounded = boundQuery(query);
        boolean hasQuery = bounded.trim().length() > 0;
        List<String> terms = this.tokens(bounded);
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM conversations c");
        if (hasQuery) {
            sql.append(this.conversationSearchWhere(terms, pinned, archived, collectionId));
        } else {
            sql.append(" WHERE 1 = 1");
            if (pinned != null) {
                sql.append(" AND c.pinned = ?");
            }
            if (archived != null) {
                sql.append(" AND c.archived = ?");
            }
            if (collectionId != null) {
                sql.append(" AND EXISTS (SELECT 1 FROM conversation_collection_members m "
                        + "WHERE m.collection_id = ? AND m.conversation_id = c.id)");
            }
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection, sql.toString());
            try {
                if (hasQuery) {
                    this.bindConversationSearch(statement, terms,
                            bounded.trim().toLowerCase(Locale.ROOT), pinned, archived, collectionId);
                } else {
                    int parameter = 1;
                    if (pinned != null) {
                        statement.setBoolean(parameter++, pinned.booleanValue());
                    }
                    if (archived != null) {
                        statement.setBoolean(parameter++, archived.booleanValue());
                    }
                    if (collectionId != null) {
                        statement.setBytes(parameter, StorageIds.toBytes(collectionId));
                    }
                }
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return result.getInt(1);
                }
            } finally {
                statement.close();
            }
            return 0;
        } catch (SQLException error) {
            throw new IllegalStateException("Could not count conversation search results", error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    /** Trims the query to the readable bound; the remainder is ignored. */
    private static String boundQuery(String query) {
        if (query == null) {
            return "";
        }
        if (query.length() <= MAX_QUERY_CHARS) {
            return query;
        }
        return query.substring(0, MAX_QUERY_CHARS);
    }

    private String conversationSearchWhere(List<String> terms, Boolean pinned,
                                           Boolean archived, UUID collectionId) {
        StringBuilder where = new StringBuilder(" WHERE ");
        where.append(this.conversationMatchSql(terms.size()));
        if (pinned != null) {
            where.append(" AND c.pinned = ?");
        }
        if (archived != null) {
            where.append(" AND c.archived = ?");
        }
        if (collectionId != null) {
            where.append(" AND EXISTS (SELECT 1 FROM conversation_collection_members m ")
                .append("WHERE m.collection_id = ? AND m.conversation_id = c.id)");
        }
        return where.toString();
    }

    private String conversationMatchSql(int termCount) {
        if (termCount == 0) {
            // Why: a query with no indexable terms still narrows the sidebar by title.
            return "(LOWER(c.title) LIKE ?)";
        }
        StringBuilder titleMatch = new StringBuilder();
        for (int index = 0; index < termCount; index++) {
            if (index > 0) {
                titleMatch.append(" AND ");
            }
            titleMatch.append("LOWER(c.title) LIKE ?");
        }
        // shortcut: title LIKE cannot use an index, fine while the sidebar is small;
        // add a trigram index if it ever holds tens of thousands of rows.
        return "(EXISTS (SELECT 1 FROM search_documents d "
            + "WHERE d.conversation_id = c.id AND d.id IN (" + this.matchSql(termCount) + ")) "
            + "OR (" + titleMatch.toString() + "))";
    }

    private int bindConversationSearch(PreparedStatement statement, List<String> terms,
                                       String titleNeedle, Boolean pinned, Boolean archived,
                                       UUID collectionId) throws SQLException {
        int parameter = 1;
        if (terms.size() > 0) {
            this.setSearchParameters(statement, terms, parameter);
            parameter += terms.size();
            statement.setInt(parameter++, terms.size());
            for (int index = 0; index < terms.size(); index++) {
                statement.setString(parameter++, "%" + terms.get(index) + "%");
            }
        } else {
            statement.setString(parameter++, "%" + titleNeedle + "%");
        }
        if (pinned != null) {
            statement.setBoolean(parameter++, pinned.booleanValue());
        }
        if (archived != null) {
            statement.setBoolean(parameter++, archived.booleanValue());
        }
        if (collectionId != null) {
            statement.setBytes(parameter++, StorageIds.toBytes(collectionId));
        }
        return parameter;
    }

    public List<ConversationCollection> collectionsForConversation(UUID conversationId) {
        ArrayList<ConversationCollection> collections =
            new ArrayList<ConversationCollection>();
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT c.id, c.name, c.metadata_json, c.created_at, c.updated_at "
                    + "FROM conversation_collections c "
                    + "JOIN conversation_collection_members m ON m.collection_id = c.id "
                    + "WHERE m.conversation_id = ? ORDER BY c.name");
            try {
                statement.setBytes(1, StorageIds.toBytes(conversationId));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    collections.add(this.readCollection(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list collections for "
                + conversationId, error);
        } finally {
            this.closeQuietly(connection);
        }
        return collections;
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

    private ConversationCollection readCollection(ResultSet result) throws SQLException {
        ConversationCollection collection = new ConversationCollection();
        collection.setId(StorageIds.fromBytes(result.getBytes("id")));
        collection.setName(result.getString("name"));
        collection.setMetadataJson(result.getString("metadata_json"));
        collection.setCreatedAt(result.getLong("created_at"));
        collection.setUpdatedAt(result.getLong("updated_at"));
        return collection;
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

            this.index(connection, message);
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
            BatchWriter writer = new BatchWriter(connection);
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
                    List<IndexTerm> terms = this.indexTokens(message.getText());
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

    public int searchCount(String query) {
        List<String> terms = this.tokens(query);
        if (terms.size() == 0) {
            return 0;
        }
        String sql = "SELECT COUNT(*) FROM (" + this.matchSql(terms.size()) + ")";
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection, sql);
            try {
                this.setSearchParameters(statement, terms, 1);
                statement.setInt(terms.size() + 1, terms.size());
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return result.getInt(1);
                }
            } finally {
                statement.close();
            }
            return 0;
        } catch (SQLException error) {
            throw new IllegalStateException("Could not count search results", error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    public List<ChatMessage> search(String query, int limit, int offset) {
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        List<String> terms = this.tokens(query);
        if (terms.size() == 0 || limit <= 0) {
            return messages;
        }
        String sql = "SELECT id, conversation_id, sequence_no, parent_message_id, role, text, "
                + "content_version, content_json, created_at, model_id, provider_account_id, "
                + "prompt_tokens, completion_tokens, cached_tokens, latency_millis, finish_reason "
                + "FROM messages m "
                + "WHERE m.id IN (" + this.matchSql(terms.size()) + ") "
                + "ORDER BY m.created_at DESC, m.sequence_no DESC LIMIT ? OFFSET ?";
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection, sql);
            try {
                this.setSearchParameters(statement, terms, 1);
                statement.setInt(terms.size() + 1, terms.size());
                statement.setInt(terms.size() + 2, limit);
                statement.setInt(terms.size() + 3, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    messages.add(this.readMessage(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not search messages", error);
        } finally {
            this.closeQuietly(connection);
        }
        return messages;
    }

    public void indexMessage(ChatMessage message) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            this.index(transaction.connection(), message);
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not index message " + message.getId(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    private void index(Connection connection, ChatMessage message) throws SQLException {
        byte[] documentId = StorageIds.toBytes(message.getId());
        this.executeWithId(connection, "DELETE FROM search_postings WHERE document_id = ?", message.getId());

        PreparedStatement document = JdbcSupport.prepare(connection,
                "MERGE INTO search_documents (id, document_type, conversation_id, message_id, title, "
                + "created_at) KEY(id) VALUES (?, 'message', ?, ?, NULL, ?)");
        try {
            document.setBytes(1, documentId);
            document.setBytes(2, StorageIds.toBytes(message.getConversationId()));
            document.setBytes(3, documentId);
            document.setLong(4, message.getCreatedAt());
            document.executeUpdate();
        } finally {
            document.close();
        }

        List<IndexTerm> terms = this.indexTokens(message.getText());
        PreparedStatement lookup = JdbcSupport.prepare(connection,
                "SELECT id FROM search_terms WHERE term = ?");
        PreparedStatement insert = JdbcSupport.prepare(connection,
                "INSERT INTO search_terms (id, term) VALUES (?, ?)");
        PreparedStatement posting = JdbcSupport.prepare(connection,
                "MERGE INTO search_postings (term_id, document_id, position) "
                + "KEY(term_id, document_id, position) VALUES (?, ?, ?)");
        HashMap<String, byte[]> termIds = new HashMap<String, byte[]>();
        try {
            for (int index = 0; index < terms.size(); index++) {
                String term = terms.get(index).getTerm();
                byte[] termId = termIds.get(term);
                if (termId == null) {
                    lookup.setString(1, term);
                    ResultSet result = lookup.executeQuery();
                    if (result.next()) {
                        termId = result.getBytes(1);
                    }
                    result.close();
                    if (termId == null) {
                        termId = StorageIds.toBytes(UUID.randomUUID());
                        insert.setBytes(1, termId);
                        insert.setString(2, term);
                        // Executed immediately so a later term in this transaction can find it.
                        insert.executeUpdate();
                    }
                    termIds.put(term, termId);
                }
                posting.setBytes(1, termId);
                posting.setBytes(2, documentId);
                posting.setInt(3, terms.get(index).getPosition());
                posting.executeUpdate();
            }
        } finally {
            closeQuietly(lookup);
            closeQuietly(insert);
            closeQuietly(posting);
        }
    }

    private String matchSql(int termCount) {
        StringBuilder placeholders = new StringBuilder();
        for (int index = 0; index < termCount; index++) {
            if (index > 0) {
                placeholders.append(", ");
            }
            placeholders.append('?');
        }
        return "SELECT p.document_id FROM search_postings p "
                + "JOIN search_terms t ON t.id = p.term_id "
                + "WHERE t.term IN (" + placeholders.toString() + ") "
                + "GROUP BY p.document_id "
                + "HAVING COUNT(DISTINCT p.term_id) = ?";
    }

    private void setSearchParameters(PreparedStatement statement, List<String> terms, int start)
            throws SQLException {
        for (int index = 0; index < terms.size(); index++) {
            statement.setString(start + index, terms.get(index));
        }
    }

    private List<String> tokens(String text) {
        ArrayList<String> terms = new ArrayList<String>();
        String normalized = normalize(text);
        Set<String> unique = new HashSet<String>();
        int start = -1;
        for (int index = 0; index <= normalized.length(); index++) {
            boolean wordCharacter = index < normalized.length()
                    && Character.isLetterOrDigit(normalized.charAt(index));
            if (wordCharacter && start < 0) {
                start = index;
            } else if (!wordCharacter && start >= 0) {
                String term = normalized.substring(start, index);
                if (term.length() >= MIN_TERM_LENGTH && !unique.contains(term)) {
                    unique.add(term);
                    terms.add(term);
                }
                start = -1;
            }
        }
        return terms;
    }

    /** Folds accents and case so indexed terms and query terms use the same alphabet. */
    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFKD);
        StringBuilder builder = new StringBuilder(decomposed.length());
        for (int index = 0; index < decomposed.length(); index++) {
            char current = decomposed.charAt(index);
            int type = Character.getType(current);
            if (type != Character.NON_SPACING_MARK && type != Character.COMBINING_SPACING_MARK
                    && type != Character.ENCLOSING_MARK) {
                builder.append(current);
            }
        }
        return builder.toString().toLowerCase(Locale.ROOT);
    }

    /** One posting per token occurrence; the position supports phrase queries and TF scoring. */
    private List<IndexTerm> indexTokens(String text) {
        ArrayList<IndexTerm> spans = new ArrayList<IndexTerm>();
        String normalized = normalize(text);
        int start = -1;
        int position = 0;
        for (int index = 0; index <= normalized.length(); index++) {
            boolean wordCharacter = index < normalized.length()
                    && Character.isLetterOrDigit(normalized.charAt(index));
            if (wordCharacter && start < 0) {
                start = index;
            } else if (!wordCharacter && start >= 0) {
                String term = normalized.substring(start, index);
                // Why: the query path drops short terms, so indexing them would only
                // create postings that can never match.
                if (term.length() >= MIN_TERM_LENGTH) {
                    spans.add(new IndexTerm(term, position++));
                }
                start = -1;
            }
        }
        return spans;
    }

    private static class IndexTerm {

        private final String term;
        private final int position;

        IndexTerm(String termValue, int positionValue) {
            this.term = termValue;
            this.position = positionValue;
        }

        String getTerm() {
            return term;
        }

        int getPosition() {
            return position;
        }
    }

    private void executeWithId(Connection connection, String sql, UUID id) throws SQLException {
        PreparedStatement statement = JdbcSupport.prepare(connection, sql);
        try {
            statement.setBytes(1, StorageIds.toBytes(id));
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    private void executeWithLong(Connection connection, String sql, long value, byte[] id)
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

    private Conversation readConversation(ResultSet result) throws SQLException {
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

    private ChatMessage readMessage(ResultSet result) throws SQLException {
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
    private static String bounded(String value, int maxChars) {
        if (value == null) {
            return "";
        }
        if (value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, maxChars);
    }

    private void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original repository error.
            }
        }
    }

    private static void closeQuietly(PreparedStatement statement) {
        if (statement != null) {
            try {
                statement.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original repository error.
            }
        }
    }

    /** Reuses one prepared statement per statement shape across every message in a batch. */
    private static final class BatchWriter {

        private final PreparedStatement messageInsert;
        private final PreparedStatement conversationUpdate;
        private final PreparedStatement postingDelete;
        private final PreparedStatement documentMerge;
        private final PreparedStatement termLookup;
        private final PreparedStatement termInsert;
        private final PreparedStatement postingMerge;
        private final HashMap<String, byte[]> termIds;

        BatchWriter(Connection connection) throws SQLException {
            this.messageInsert = JdbcSupport.prepare(connection,
                    "MERGE INTO messages (id, conversation_id, sequence_no, parent_message_id, role, "
                    + "text, content_version, content_json, created_at, model_id, provider_account_id, "
                    + "prompt_tokens, completion_tokens, cached_tokens, latency_millis, finish_reason) "
                    + "KEY(id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
            this.conversationUpdate = JdbcSupport.prepare(connection,
                    "UPDATE conversations SET updated_at = ? WHERE id = ?");
            this.postingDelete = JdbcSupport.prepare(connection,
                    "DELETE FROM search_postings WHERE document_id = ?");
            this.documentMerge = JdbcSupport.prepare(connection,
                    "MERGE INTO search_documents (id, document_type, conversation_id, message_id, title, "
                    + "created_at) KEY(id) VALUES (?, 'message', ?, ?, NULL, ?)");
            this.termLookup = JdbcSupport.prepare(connection,
                    "SELECT id FROM search_terms WHERE term = ?");
            this.termInsert = JdbcSupport.prepare(connection,
                    "INSERT INTO search_terms (id, term) VALUES (?, ?)");
            this.postingMerge = JdbcSupport.prepare(connection,
                    "MERGE INTO search_postings (term_id, document_id, position) "
                    + "KEY(term_id, document_id, position) VALUES (?, ?, ?)");
            this.termIds = new HashMap<String, byte[]>();
        }

        void addMessage(ChatMessage message, long sequence) throws SQLException {
            this.messageInsert.setBytes(1, StorageIds.toBytes(message.getId()));
            this.messageInsert.setBytes(2, StorageIds.toBytes(message.getConversationId()));
            this.messageInsert.setLong(3, sequence);
            this.messageInsert.setBytes(4, StorageIds.toBytes(message.getParentMessageId()));
            this.messageInsert.setString(5, message.getRole());
            this.messageInsert.setString(6, message.getText());
            this.messageInsert.setInt(7, message.getContentVersion());
            this.messageInsert.setString(8, message.getContentJson());
            this.messageInsert.setLong(9, message.getCreatedAt());
            this.messageInsert.setString(10, bounded(message.getModelId(), MAX_MODEL_ID_CHARS));
            this.messageInsert.setString(11,
                bounded(message.getProviderAccountId(), MAX_PROVIDER_ACCOUNT_CHARS));
            this.messageInsert.setLong(12, message.getPromptTokens());
            this.messageInsert.setLong(13, message.getCompletionTokens());
            this.messageInsert.setLong(14, message.getCachedTokens());
            this.messageInsert.setLong(15, message.getLatencyMillis());
            this.messageInsert.setString(16,
                bounded(message.getFinishReason(), MAX_FINISH_REASON_CHARS));
            this.messageInsert.addBatch();
        }

        void touchConversation(ChatMessage message) throws SQLException {
            this.conversationUpdate.setLong(1, message.getCreatedAt());
            this.conversationUpdate.setBytes(2, StorageIds.toBytes(message.getConversationId()));
            this.conversationUpdate.addBatch();
        }

        void removePostings(byte[] documentId) throws SQLException {
            this.postingDelete.setBytes(1, documentId);
            this.postingDelete.addBatch();
        }

        void mergeDocument(ChatMessage message, byte[] documentId) throws SQLException {
            this.documentMerge.setBytes(1, documentId);
            this.documentMerge.setBytes(2, StorageIds.toBytes(message.getConversationId()));
            this.documentMerge.setBytes(3, documentId);
            this.documentMerge.setLong(4, message.getCreatedAt());
            this.documentMerge.addBatch();
        }

        /** Caches term identifiers because batched inserts are not visible to later lookups. */
        byte[] termId(String term) throws SQLException {
            byte[] cached = this.termIds.get(term);
            if (cached != null) {
                return cached;
            }
            this.termLookup.setString(1, term);
            ResultSet result = this.termLookup.executeQuery();
            byte[] found = null;
            if (result.next()) {
                found = result.getBytes(1);
            }
            result.close();
            if (found == null) {
                found = StorageIds.toBytes(UUID.randomUUID());
                this.termInsert.setBytes(1, found);
                this.termInsert.setString(2, term);
                this.termInsert.addBatch();
            }
            this.termIds.put(term, found);
            return found;
        }

        void addPosting(byte[] termId, byte[] documentId, int position) throws SQLException {
            this.postingMerge.setBytes(1, termId);
            this.postingMerge.setBytes(2, documentId);
            this.postingMerge.setInt(3, position);
            this.postingMerge.addBatch();
        }

        void execute() throws SQLException {
            this.messageInsert.executeBatch();
            this.conversationUpdate.executeBatch();
            this.postingDelete.executeBatch();
            this.documentMerge.executeBatch();
            this.termInsert.executeBatch();
            this.postingMerge.executeBatch();
        }

        void close() {
            closeQuietly(this.messageInsert);
            closeQuietly(this.conversationUpdate);
            closeQuietly(this.postingDelete);
            closeQuietly(this.documentMerge);
            closeQuietly(this.termLookup);
            closeQuietly(this.termInsert);
            closeQuietly(this.postingMerge);
        }
    }
}
