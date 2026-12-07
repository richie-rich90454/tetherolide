package com.tetherolide.knowledge;

import com.tetherolide.provider.Json;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Persists knowledge collections and their membership.
 *
 * <p>The two tables are created on first use with IF NOT EXISTS instead of a
 * versioned migration because this package cannot add migration files.
 * Count lookups are cached and the cache is dropped after every write.</p>
 */
public final class KnowledgeCollectionRepository {

    public static final int MAX_PAGE_SIZE = 200;
    public static final int MAX_NAME_LENGTH = 256;
    private static final int MAX_QUERY_TERMS = 8;
    private static final int TIMEOUT_SECONDS = 30;

    private final Database database;
    private final Object cacheLock = new Object();
    private final HashMap<String, Integer> countCache = new HashMap<String, Integer>();
    private long cacheVersion;
    private volatile boolean schemaReady;

    public KnowledgeCollectionRepository(Database database) {
        if (database == null) {
            throw new IllegalArgumentException("Database is required");
        }
        this.database = database;
    }

    public KnowledgeCollection create(String name) {
        String clean = cleanName(name);
        KnowledgeCollection collection = new KnowledgeCollection();
        collection.setName(clean);
        write(new Write() {
            public void run(Connection connection) throws SQLException {
                PreparedStatement statement = prepare(connection,
                    "INSERT INTO knowledge_collections (id, name, created_at, updated_at) "
                    + "VALUES (?, ?, ?, ?)");
                try {
                    statement.setBytes(1, bytes(collection.getId()));
                    statement.setString(2, collection.getName());
                    statement.setLong(3, collection.getCreatedAt());
                    statement.setLong(4, collection.getUpdatedAt());
                    statement.executeUpdate();
                } finally {
                    statement.close();
                }
            }
        });
        return collection;
    }

    /** Renames a collection; returns false when the id no longer exists. */
    public boolean rename(UUID id, String name) {
        if (id == null) {
            return false;
        }
        String clean = cleanName(name);
        final UUID target = id;
        final String value = clean;
        final long now = System.currentTimeMillis();
        final int[] changed = new int[1];
        write(new Write() {
            public void run(Connection connection) throws SQLException {
                PreparedStatement statement = prepare(connection,
                    "UPDATE knowledge_collections SET name = ?, updated_at = ? WHERE id = ?");
                try {
                    statement.setString(1, value);
                    statement.setLong(2, now);
                    statement.setBytes(3, bytes(target));
                    changed[0] = statement.executeUpdate();
                } finally {
                    statement.close();
                }
            }
        });
        return changed[0] > 0;
    }

    /** Deletes a collection and its membership rows; returns false when missing. */
    public boolean delete(UUID id) {
        if (id == null) {
            return false;
        }
        final UUID target = id;
        final boolean[] deleted = new boolean[1];
        write(new Write() {
            public void run(Connection connection) throws SQLException {
                PreparedStatement statement = prepare(connection,
                    "DELETE FROM knowledge_collections WHERE id = ?");
                try {
                    statement.setBytes(1, bytes(target));
                    deleted[0] = statement.executeUpdate() > 0;
                } finally {
                    statement.close();
                }
            }
        });
        return deleted[0];
    }

    /** Adds one item to a collection, ignoring an existing membership. */
    public boolean addItem(UUID collectionId, UUID itemId) {
        if (collectionId == null || itemId == null) {
            return false;
        }
        final UUID collection = collectionId;
        final UUID item = itemId;
        final long now = System.currentTimeMillis();
        final boolean[] changed = new boolean[1];
        write(new Write() {
            public void run(Connection connection) throws SQLException {
                PreparedStatement exists = prepare(connection,
                    "SELECT 1 FROM knowledge_collection_members "
                    + "WHERE collection_id = ? AND item_id = ?");
                try {
                    exists.setBytes(1, bytes(collection));
                    exists.setBytes(2, bytes(item));
                    ResultSet result = exists.executeQuery();
                    if (result.next()) {
                        return;
                    }
                } finally {
                    exists.close();
                }
                PreparedStatement statement = prepare(connection,
                    "INSERT INTO knowledge_collection_members "
                    + "(collection_id, item_id, added_at) VALUES (?, ?, ?)");
                try {
                    statement.setBytes(1, bytes(collection));
                    statement.setBytes(2, bytes(item));
                    statement.setLong(3, now);
                    changed[0] = statement.executeUpdate() > 0;
                } finally {
                    statement.close();
                }
            }
        });
        return changed[0];
    }

    /** Removes one item from a collection; returns false when it was not a member. */
    public boolean removeItem(UUID collectionId, UUID itemId) {
        if (collectionId == null || itemId == null) {
            return false;
        }
        final UUID collection = collectionId;
        final UUID item = itemId;
        final boolean[] changed = new boolean[1];
        write(new Write() {
            public void run(Connection connection) throws SQLException {
                PreparedStatement statement = prepare(connection,
                    "DELETE FROM knowledge_collection_members "
                    + "WHERE collection_id = ? AND item_id = ?");
                try {
                    statement.setBytes(1, bytes(collection));
                    statement.setBytes(2, bytes(item));
                    changed[0] = statement.executeUpdate() > 0;
                } finally {
                    statement.close();
                }
            }
        });
        return changed[0];
    }

    public List<KnowledgeCollection> list(int limit, int offset) {
        ArrayList<KnowledgeCollection> collections = new ArrayList<KnowledgeCollection>();
        int size = boundedLimit(limit);
        if (size == 0) {
            return collections;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            this.ensureSchema(connection);
            PreparedStatement statement = prepare(connection,
                "SELECT id, name, created_at, updated_at FROM knowledge_collections "
                + "ORDER BY name, id LIMIT ? OFFSET ?");
            try {
                statement.setInt(1, size);
                statement.setInt(2, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    collections.add(readCollection(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list knowledge collections", error);
        } finally {
            closeQuietly(connection);
        }
        return collections;
    }

    public int count() {
        return cachedCount("all", new Count() {
            public int read(Connection connection) throws SQLException {
                PreparedStatement statement = prepare(connection,
                    "SELECT COUNT(*) FROM knowledge_collections");
                try {
                    ResultSet result = statement.executeQuery();
                    return result.next() ? result.getInt(1) : 0;
                } finally {
                    statement.close();
                }
            }
        });
    }

    public int countItems(UUID collectionId) {
        if (collectionId == null) {
            return 0;
        }
        final UUID collection = collectionId;
        return cachedCount("items:" + collection, new Count() {
            public int read(Connection connection) throws SQLException {
                PreparedStatement statement = prepare(connection,
                    "SELECT COUNT(*) FROM knowledge_collection_members WHERE collection_id = ?");
                try {
                    statement.setBytes(1, bytes(collection));
                    ResultSet result = statement.executeQuery();
                    return result.next() ? result.getInt(1) : 0;
                } finally {
                    statement.close();
                }
            }
        });
    }

    /** Counts the items that {@link #items} would return for the same filters. */
    public int countItems(UUID collectionId, String query, String tag) {
        if (collectionId == null) {
            return 0;
        }
        final UUID collection = collectionId;
        final List<String> terms = terms(query);
        final String tagValue = tag == null ? "" : tag.trim();
        return cachedCount("filtered:" + collection + '\u0000' + tagValue + '\u0000'
            + String.valueOf(query), new Count() {
            public int read(Connection connection) throws SQLException {
                PreparedStatement statement = prepare(connection,
                    "SELECT COUNT(*) FROM knowledge_collection_members m "
                    + "JOIN knowledge_entries k ON k.id = m.item_id "
                    + whereSql(terms, tagValue));
                try {
                    bindFilters(statement, collection, terms, tagValue, 1);
                    ResultSet result = statement.executeQuery();
                    return result.next() ? result.getInt(1) : 0;
                } finally {
                    statement.close();
                }
            }
        });
    }

    /** Items in one collection, optionally narrowed by text and tag, newest first. */
    public List<KnowledgeItem> items(UUID collectionId, String query, String tag,
                                     int limit, int offset) {
        ArrayList<KnowledgeItem> items = new ArrayList<KnowledgeItem>();
        int size = boundedLimit(limit);
        if (collectionId == null || size == 0) {
            return items;
        }
        List<String> terms = terms(query);
        String sql = "SELECT k.id, k.title, k.source_type, k.source_id, k.text, k.tags_json, "
            + "k.created_at, k.updated_at, k.favorite, k.archived "
            + "FROM knowledge_collection_members m "
            + "JOIN knowledge_entries k ON k.id = m.item_id "
            + whereSql(terms, tag)
            + " ORDER BY k.updated_at DESC, k.id DESC LIMIT ? OFFSET ?";
        Connection connection = null;
        try {
            connection = this.database.connection();
            this.ensureSchema(connection);
            PreparedStatement statement = prepare(connection, sql);
            try {
                int parameter = bindFilters(statement, collectionId, terms, tag, 1);
                statement.setInt(parameter++, size);
                statement.setInt(parameter, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    items.add(readItem(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list collection items", error);
        } finally {
            closeQuietly(connection);
        }
        return items;
    }

    /** Streams a whole collection through the existing export sink, page by page. */
    public void exportCollection(UUID collectionId, int pageSize,
                                 KnowledgeRepository.ExportSink sink) {
        if (sink == null) {
            throw new IllegalArgumentException("Export sink is required");
        }
        int size = boundedLimit(pageSize <= 0 ? MAX_PAGE_SIZE : pageSize);
        int offset = 0;
        while (true) {
            List<KnowledgeItem> page = this.items(collectionId, null, null, size, offset);
            for (int index = 0; index < page.size(); index++) {
                sink.accept(page.get(index));
            }
            if (page.size() < size) {
                return;
            }
            offset += size;
        }
    }

    /** Collections that currently contain the item, bounded by the page size. */
    public List<KnowledgeCollection> collectionsForItem(UUID itemId) {
        ArrayList<KnowledgeCollection> collections = new ArrayList<KnowledgeCollection>();
        if (itemId == null) {
            return collections;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            this.ensureSchema(connection);
            PreparedStatement statement = prepare(connection,
                "SELECT c.id, c.name, c.created_at, c.updated_at FROM knowledge_collections c "
                + "JOIN knowledge_collection_members m ON m.collection_id = c.id "
                + "WHERE m.item_id = ? ORDER BY c.name, c.id LIMIT ?");
            try {
                statement.setBytes(1, bytes(itemId));
                statement.setInt(2, MAX_PAGE_SIZE);
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    collections.add(readCollection(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list item collections", error);
        } finally {
            closeQuietly(connection);
        }
        return collections;
    }

    /** Drops cached counts; call after changes made through another repository. */
    public void invalidate() {
        synchronized (this.cacheLock) {
            this.cacheVersion++;
            this.countCache.clear();
        }
    }

    private String whereSql(List<String> terms, String tag) {
        StringBuilder sql = new StringBuilder("WHERE m.collection_id = ?");
        if (tag != null && tag.trim().length() > 0) {
            sql.append(" AND LOCATE(?, LOWER(k.tags_json)) > 0");
        }
        for (int index = 0; index < terms.size(); index++) {
            sql.append(" AND (LOWER(k.title) LIKE ? OR LOWER(k.text) LIKE ? "
                + "OR LOWER(k.tags_json) LIKE ? OR LOWER(k.source_type) LIKE ?)");
        }
        return sql.toString();
    }

    private int bindFilters(PreparedStatement statement, UUID collectionId,
                            List<String> terms, String tag, int start) throws SQLException {
        int index = start;
        statement.setBytes(index++, bytes(collectionId));
        if (tag != null && tag.trim().length() > 0) {
            statement.setString(index++, Json.quote(tag.trim()).toLowerCase(Locale.ROOT));
        }
        for (int term = 0; term < terms.size(); term++) {
            String pattern = "%" + terms.get(term) + "%";
            statement.setString(index++, pattern);
            statement.setString(index++, pattern);
            statement.setString(index++, pattern);
            statement.setString(index++, pattern);
        }
        return index;
    }

    private static List<String> terms(String query) {
        ArrayList<String> terms = new ArrayList<String>();
        if (query == null) {
            return terms;
        }
        String lower = query.toLowerCase(Locale.ROOT);
        int start = -1;
        for (int index = 0; index <= lower.length(); index++) {
            boolean word = index < lower.length() && Character.isLetterOrDigit(lower.charAt(index));
            if (word && start < 0) {
                start = index;
            } else if (!word && start >= 0) {
                String term = lower.substring(start, index);
                if (term.length() >= 2 && terms.size() < MAX_QUERY_TERMS) {
                    terms.add(term);
                }
                start = -1;
            }
        }
        return terms;
    }

    private int cachedCount(String key, Count counter) {
        long version;
        synchronized (this.cacheLock) {
            Integer cached = this.countCache.get(key);
            if (cached != null) {
                return cached.intValue();
            }
            version = this.cacheVersion;
        }
        int value;
        Connection connection = null;
        try {
            connection = this.database.connection();
            this.ensureSchema(connection);
            value = counter.read(connection);
        } catch (SQLException error) {
            throw new IllegalStateException("Could not count knowledge collections", error);
        } finally {
            closeQuietly(connection);
        }
        synchronized (this.cacheLock) {
            // A write that committed during the read must win over this stale value.
            if (version == this.cacheVersion) {
                if (this.countCache.size() >= 64) {
                    this.countCache.clear();
                }
                this.countCache.put(key, Integer.valueOf(value));
            }
        }
        return value;
    }

    private void write(Write work) {
        ConversationRepository.acquireWriterLock(this.database);
        try {
            Connection connection = null;
            try {
                connection = this.database.connection();
                this.ensureSchema(connection);
                work.run(connection);
                this.invalidate();
            } catch (SQLException error) {
                throw new IllegalStateException("Could not change knowledge collections", error);
            } finally {
                closeQuietly(connection);
            }
        } finally {
            ConversationRepository.releaseWriterLock(this.database);
        }
    }

    private void ensureSchema(Connection connection) throws SQLException {
        if (this.schemaReady) {
            return;
        }
        Statement statement = connection.createStatement();
        try {
            statement.execute("CREATE TABLE IF NOT EXISTS knowledge_collections ("
                + "id BINARY(16) PRIMARY KEY, name VARCHAR(256) NOT NULL UNIQUE, "
                + "created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL)");
            statement.execute("CREATE TABLE IF NOT EXISTS knowledge_collection_members ("
                + "collection_id BINARY(16) NOT NULL, item_id BINARY(16) NOT NULL, "
                + "added_at BIGINT NOT NULL, PRIMARY KEY (collection_id, item_id), "
                + "FOREIGN KEY (collection_id) REFERENCES knowledge_collections(id) "
                + "ON DELETE CASCADE, "
                + "FOREIGN KEY (item_id) REFERENCES knowledge_entries(id) ON DELETE CASCADE)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_knowledge_collection_members_item "
                + "ON knowledge_collection_members(item_id)");
        } finally {
            statement.close();
        }
        this.schemaReady = true;
    }

    private static String cleanName(String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.length() == 0) {
            throw new IllegalArgumentException("Collection name is required");
        }
        if (clean.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Collection name is longer than "
                + MAX_NAME_LENGTH + " characters");
        }
        return clean;
    }

    private static int boundedLimit(int limit) {
        if (limit <= 0) {
            return 0;
        }
        return Math.min(limit, MAX_PAGE_SIZE);
    }

    private static KnowledgeCollection readCollection(ResultSet result) throws SQLException {
        KnowledgeCollection collection = new KnowledgeCollection();
        collection.setId(uuid(result.getBytes(1)));
        collection.setName(result.getString(2));
        collection.setCreatedAt(result.getLong(3));
        collection.setUpdatedAt(result.getLong(4));
        return collection;
    }

    private static KnowledgeItem readItem(ResultSet result) throws SQLException {
        KnowledgeItem item = new KnowledgeItem();
        item.setId(uuid(result.getBytes(1)));
        item.setTitle(result.getString(2));
        item.setSourceType(result.getString(3));
        item.setSourceId(result.getString(4));
        item.setText(result.getString(5));
        item.setTags(tags(result.getString(6)));
        item.setCreatedAt(result.getLong(7));
        item.setUpdatedAt(result.getLong(8));
        item.setFavorite(result.getBoolean(9));
        item.setArchived(result.getBoolean(10));
        return item;
    }

    private static List<String> tags(String json) {
        ArrayList<String> result = new ArrayList<String>();
        if (json == null || json.length() == 0) {
            return result;
        }
        try {
            result.addAll(Json.elements(json));
        } catch (IOException error) {
            throw new IllegalStateException("Could not read knowledge tags", error);
        }
        return result;
    }

    private static PreparedStatement prepare(Connection connection, String sql)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setQueryTimeout(TIMEOUT_SECONDS);
        return statement;
    }

    private static byte[] bytes(UUID id) {
        if (id == null) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(id.getMostSignificantBits());
        buffer.putLong(id.getLeastSignificantBits());
        return buffer.array();
    }

    private static UUID uuid(byte[] value) {
        if (value == null || value.length != 16) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(value);
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    private static void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original repository error.
            }
        }
    }

    /** One unit of work against a checked-out connection. */
    private interface Write {
        void run(Connection connection) throws SQLException;
    }

    /** One bounded count query. */
    private interface Count {
        int read(Connection connection) throws SQLException;
    }
}
