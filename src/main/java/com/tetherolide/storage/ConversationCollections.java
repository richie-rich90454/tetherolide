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

/** Conversation collection membership and metadata. */
final class ConversationCollections {

    private final ConversationRepository owner;

    ConversationCollections(ConversationRepository ownerValue) {
        this.owner = ownerValue;
    }

    public void saveCollection(ConversationCollection collection) {
        collection.setUpdatedAt(System.currentTimeMillis());
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(owner.database);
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
            connection = owner.database.connection();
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
            return null; // why: no row means no collection
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read collection " + id, error);
        } finally {
            owner.closeQuietly(connection);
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
            connection = owner.database.connection();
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
            owner.closeQuietly(connection);
        }
        return collections;
    }

    public int countCollections() {
        Connection connection = null;
        try {
            connection = owner.database.connection();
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
            owner.closeQuietly(connection);
        }
    }

    public boolean renameCollection(UUID id, String name) {
        if (id == null || name == null || name.trim().length() == 0) {
            throw new IllegalArgumentException("Collection id and name are required");
        }
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(owner.database);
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
            transaction = new WriteTransaction(owner.database);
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
            transaction = new WriteTransaction(owner.database);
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
            transaction = new WriteTransaction(owner.database);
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
            connection = owner.database.connection();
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
                    conversations.add(owner.readConversation(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list collection " + collectionId, error);
        } finally {
            owner.closeQuietly(connection);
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

    public List<ConversationCollection> collectionsForConversation(UUID conversationId) {
        ArrayList<ConversationCollection> collections =
            new ArrayList<ConversationCollection>();
        Connection connection = null;
        try {
            connection = owner.database.connection();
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
            owner.closeQuietly(connection);
        }
        return collections;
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
}
