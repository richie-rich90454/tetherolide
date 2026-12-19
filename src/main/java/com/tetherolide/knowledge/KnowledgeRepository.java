package com.tetherolide.knowledge;

import com.tetherolide.domain.Ids;
import com.tetherolide.provider.Json;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Persists knowledge items and indexes their terms in the shared inverted index. */
public final class KnowledgeRepository {

    private static final int MAX_TERMS_PER_ITEM = 2048;
    private static final int MAX_TERM_LENGTH = 256;
    private static final int TIMEOUT_SECONDS = 30;
    private static final int DEFAULT_EXPORT_PAGE_SIZE = 500;
    private static final int COUNT_CACHE_LIMIT = 64;

    private final Database database;
    private final Object cacheLock = new Object();
    private final LinkedHashMap<String, Integer> countCache =
            new LinkedHashMap<String, Integer>();
    private List<String> cachedTags;
    private boolean tagsCached;
    private long cacheVersion;

    public KnowledgeRepository(Database database) {
        if (database == null) {
            throw new IllegalArgumentException("Database is required");
        }
        this.database = database;
    }

    public void save(KnowledgeItem item) {
        if (item == null) {
            throw new IllegalArgumentException("Knowledge item is required");
        }
        ArrayList<KnowledgeItem> items = new ArrayList<KnowledgeItem>();
        items.add(item);
        this.saveAll(items);
    }

    /** Saves a group of items and their search postings in one database transaction. */
    public void saveAll(List<KnowledgeItem> items) {
        if (items == null) {
            throw new IllegalArgumentException("Knowledge items are required");
        }
        ArrayList<KnowledgeItem> validated = new ArrayList<KnowledgeItem>(items);
        for (int index = 0; index < validated.size(); index++) {
            KnowledgeItem item = validated.get(index);
            if (item == null || item.getId() == null) {
                throw new IllegalArgumentException("Knowledge items need a non-null id");
            }
        }
        if (validated.isEmpty()) {
            return;
        }
        ConversationRepository.acquireWriterLock(this.database);
        try {
            Connection connection = null;
            try {
                connection = this.database.connection();
                connection.setAutoCommit(false);
                IndexWriter writer = new IndexWriter(connection);
                try {
                    for (int index = 0; index < validated.size(); index++) {
                        KnowledgeItem item = validated.get(index);
                        item.setUpdatedAt(System.currentTimeMillis());
                        this.writeItem(connection, item);
                        writer.index(item);
                    }
                } finally {
                    writer.close();
                }
                connection.commit();
                this.invalidateCaches();
            } catch (SQLException error) {
                this.rollback(connection);
                throw new IllegalStateException("Could not save knowledge items", error);
            } catch (RuntimeException error) {
                this.rollback(connection);
                throw error;
            } finally {
                this.restoreAndClose(connection);
            }
        } finally {
            ConversationRepository.releaseWriterLock(this.database);
        }
    }

    public KnowledgeItem find(UUID id) {
        if (id == null) {
            return null; // why: a null id cannot match an item
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = this.prepare(connection,
                "SELECT id, title, source_type, source_id, text, tags_json, created_at, "
                + "updated_at, favorite, archived "
                + "FROM knowledge_entries WHERE id = ?");
            try {
                statement.setBytes(1, this.bytes(id));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return this.readItem(result);
                }
                return null; // why: no row means no item
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read knowledge item " + id, error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    public List<KnowledgeItem> list(int limit, int offset) {
        ArrayList<KnowledgeItem> items = new ArrayList<KnowledgeItem>();
        if (limit <= 0) {
            return items;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = this.prepare(connection,
                "SELECT id, title, source_type, source_id, text, tags_json, created_at, "
                + "updated_at, favorite, archived "
                + "FROM knowledge_entries ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?");
            try {
                statement.setInt(1, limit);
                statement.setInt(2, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    items.add(this.readItem(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list knowledge items", error);
        } finally {
            this.closeQuietly(connection);
        }
        return items;
    }

    public List<KnowledgeItem> search(String query, int limit, int offset) {
        ArrayList<KnowledgeItem> items = new ArrayList<KnowledgeItem>();
        List<String> terms = this.tokens(query);
        if (terms.size() == 0 || limit <= 0) {
            return items;
        }
        String sql = "SELECT id, title, source_type, source_id, text, tags_json, created_at, "
            + "updated_at, favorite, archived "
            + "FROM knowledge_entries WHERE id IN (" + this.matchSql(terms.size()) + ") "
            + "ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?";
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = this.prepare(connection, sql);
            try {
                for (int index = 0; index < terms.size(); index++) {
                    statement.setString(index + 1, terms.get(index));
                }
                statement.setInt(terms.size() + 1, terms.size());
                statement.setInt(terms.size() + 2, limit);
                statement.setInt(terms.size() + 3, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    items.add(this.readItem(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not search knowledge items", error);
        } finally {
            this.closeQuietly(connection);
        }
        return items;
    }

    /** Returns active items by default, or archived items when archivedOnly is true. */
    public List<KnowledgeItem> list(boolean favoritesOnly, boolean archivedOnly, String tag,
                                    String sort, boolean ascending, int limit, int offset) {
        return this.list("", favoritesOnly, archivedOnly, tag, sort, ascending, limit, offset);
    }

    /** Returns items matching a text query and optional Library filters. */
    public List<KnowledgeItem> list(String query, boolean favoritesOnly, boolean archivedOnly,
                                    String tag, String sort, boolean ascending, int limit, int offset) {
        ArrayList<KnowledgeItem> items = new ArrayList<KnowledgeItem>();
        List<String> terms = this.tokens(query);
        if (limit <= 0) {
            return items;
        }
        String sql = "SELECT id, title, source_type, source_id, text, tags_json, created_at, "
            + "updated_at, favorite, archived FROM knowledge_entries "
            + this.whereSql(terms, favoritesOnly, archivedOnly, tag)
            + " ORDER BY " + this.sortColumn(sort) + (ascending ? " ASC" : " DESC")
            + ", id" + (ascending ? " ASC" : " DESC") + " LIMIT ? OFFSET ?";
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = this.prepare(connection, sql);
            try {
                int parameter = this.bindFilters(statement, terms, favoritesOnly,
                    archivedOnly, tag, 1);
                statement.setInt(parameter++, limit);
                statement.setInt(parameter, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    items.add(this.readItem(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list library knowledge items", error);
        } finally {
            this.closeQuietly(connection);
        }
        return items;
    }

    /** Counts active or archived entries matching the same filters as {@link #list}. */
    public int count(boolean favoritesOnly, boolean archivedOnly, String tag) {
        return this.count("", favoritesOnly, archivedOnly, tag);
    }

    public int count(String query, boolean favoritesOnly, boolean archivedOnly, String tag) {
        String key = String.valueOf(query) + '\u0000' + favoritesOnly + '\u0000'
            + archivedOnly + '\u0000' + String.valueOf(tag);
        long version;
        synchronized (this.cacheLock) {
            Integer cached = this.countCache.get(key);
            if (cached != null) {
                return cached.intValue();
            }
            version = this.cacheVersion;
        }
        int value = this.readCount(query, favoritesOnly, archivedOnly, tag);
        synchronized (this.cacheLock) {
            // A write that committed during the read must win over this stale value.
            if (version == this.cacheVersion) {
                if (this.countCache.size() >= COUNT_CACHE_LIMIT) {
                    this.countCache.clear();
                }
                this.countCache.put(key, Integer.valueOf(value));
            }
        }
        return value;
    }

    private int readCount(String query, boolean favoritesOnly, boolean archivedOnly, String tag) {
        List<String> terms = this.tokens(query);
        String sql = "SELECT COUNT(*) FROM knowledge_entries "
            + this.whereSql(terms, favoritesOnly, archivedOnly, tag);
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = this.prepare(connection, sql);
            try {
                this.bindFilters(statement, terms, favoritesOnly, archivedOnly, tag, 1);
                ResultSet result = statement.executeQuery();
                return result.next() ? result.getInt(1) : 0;
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not count library knowledge items", error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    /** Returns the distinct tags across saved items, ordered case-insensitively. */
    public List<String> tags() {
        long version;
        synchronized (this.cacheLock) {
            if (this.tagsCached) {
                return new ArrayList<String>(this.cachedTags);
            }
            version = this.cacheVersion;
        }
        ArrayList<String> result = this.readTags();
        synchronized (this.cacheLock) {
            // A write that committed during the read must win over this stale value.
            if (version == this.cacheVersion) {
                this.cachedTags = result;
                this.tagsCached = true;
            }
            return new ArrayList<String>(result);
        }
    }

    private ArrayList<String> readTags() {
        LinkedHashMap<String, String> unique = new LinkedHashMap<String, String>();
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = this.prepare(connection,
                "SELECT tags_json FROM knowledge_entries ORDER BY title, id");
            try {
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    this.collectTags(this.tags(result.getString(1)), unique);
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list knowledge tags", error);
        } finally {
            this.closeQuietly(connection);
        }
        ArrayList<String> result = new ArrayList<String>(unique.values());
        java.util.Collections.sort(result, String.CASE_INSENSITIVE_ORDER);
        return result;
    }

    private void collectTags(List<String> itemTags, LinkedHashMap<String, String> unique) {
        for (int index = 0; index < itemTags.size(); index++) {
            String value = itemTags.get(index).trim();
            if (value.length() > 0) {
                String key = value.toLowerCase(Locale.ROOT);
                if (!unique.containsKey(key)) {
                    unique.put(key, value);
                }
            }
        }
    }

    public boolean setFavorite(UUID id, boolean favorite) {
        return this.updateFlag(id, "favorite", favorite);
    }

    public boolean setArchived(UUID id, boolean archived) {
        return this.updateFlag(id, "archived", archived);
    }

    /** Updates an existing item and refreshes its indexed searchable content. */
    public boolean update(KnowledgeItem item) {
        if (item == null || item.getId() == null) {
            return false;
        }
        ConversationRepository.acquireWriterLock(this.database);
        try {
            Connection connection = null;
            IndexWriter writer = null;
            try {
                connection = this.database.connection();
                connection.setAutoCommit(false);
                item.setUpdatedAt(System.currentTimeMillis());
                PreparedStatement statement = this.prepare(connection,
                    "UPDATE knowledge_entries SET title = ?, source_type = ?, source_id = ?, "
                    + "text = ?, tags_json = ?, created_at = ?, updated_at = ?, favorite = ?, "
                    + "archived = ? WHERE id = ?");
                int changed;
                try {
                    this.bindItem(statement, item, false);
                    changed = statement.executeUpdate();
                } finally {
                    statement.close();
                }
                if (changed > 0) {
                    writer = new IndexWriter(connection);
                    writer.index(item);
                }
                connection.commit();
                if (changed > 0) {
                    this.invalidateCaches();
                }
                return changed > 0;
            } catch (SQLException error) {
                this.rollback(connection);
                throw new IllegalStateException("Could not update knowledge item " + item.getId(), error);
            } catch (RuntimeException error) {
                // Why: a runtime failure mid-update must not let the finally block's
                // auto-commit setting commit a partial update and index change.
                this.rollback(connection);
                throw error;
            } finally {
                if (writer != null) {
                    writer.close();
                }
                this.restoreAndClose(connection);
            }
        } finally {
            ConversationRepository.releaseWriterLock(this.database);
        }
    }

    public int delete(UUID id) {
        if (id == null) {
            return 0;
        }
        ConversationRepository.acquireWriterLock(this.database);
        try {
            Connection connection = null;
            int deleted = 0;
            try {
                connection = this.database.connection();
                connection.setAutoCommit(false);
                PreparedStatement document = this.prepare(connection,
                    "DELETE FROM search_documents WHERE id = ?");
                try {
                    document.setBytes(1, this.bytes(id));
                    document.executeUpdate();
                } finally {
                    document.close();
                }
                PreparedStatement entry = this.prepare(connection,
                    "DELETE FROM knowledge_entries WHERE id = ?");
                try {
                    entry.setBytes(1, this.bytes(id));
                    deleted = entry.executeUpdate();
                } finally {
                    entry.close();
                }
                connection.commit();
                this.invalidateCaches();
            } catch (SQLException error) {
                this.rollback(connection);
                throw new IllegalStateException("Could not delete knowledge item " + id, error);
            } catch (RuntimeException error) {
                this.rollback(connection);
                throw error;
            } finally {
                this.restoreAndClose(connection);
            }
            return deleted;
        } finally {
            ConversationRepository.releaseWriterLock(this.database);
        }
    }

    private void writeItem(Connection connection, KnowledgeItem item) throws SQLException {
        PreparedStatement statement = this.prepare(connection,
            "MERGE INTO knowledge_entries (id, title, source_type, source_id, text, tags_json, "
            + "created_at, updated_at, favorite, archived) KEY(id) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
        try {
            this.bindItem(statement, item, true);
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    private void bindItem(PreparedStatement statement, KnowledgeItem item, boolean includeId)
            throws SQLException {
        int index = 1;
        if (includeId) {
            statement.setBytes(index++, this.bytes(item.getId()));
        }
        statement.setString(index++, item.getTitle());
        statement.setString(index++, item.getSourceType());
        statement.setString(index++, item.getSourceId());
        statement.setString(index++, item.getText());
        statement.setString(index++, this.tagsJson(item.getTags()));
        statement.setLong(index++, item.getCreatedAt());
        statement.setLong(index++, item.getUpdatedAt());
        statement.setBoolean(index++, item.isFavorite());
        statement.setBoolean(index++, item.isArchived());
        if (!includeId) {
            statement.setBytes(index, this.bytes(item.getId()));
        }
    }

    private boolean updateFlag(UUID id, String column, boolean value) {
        if (id == null) {
            return false;
        }
        ConversationRepository.acquireWriterLock(this.database);
        try {
            Connection connection = null;
            try {
                connection = this.database.connection();
                PreparedStatement statement = this.prepare(connection,
                    "UPDATE knowledge_entries SET " + column + " = ?, updated_at = ? WHERE id = ?");
                boolean changed;
                try {
                    statement.setBoolean(1, value);
                    statement.setLong(2, System.currentTimeMillis());
                    statement.setBytes(3, this.bytes(id));
                    changed = statement.executeUpdate() > 0;
                } finally {
                    statement.close();
                }
                if (changed) {
                    this.invalidateCaches();
                }
                return changed;
            } catch (SQLException error) {
                throw new IllegalStateException("Could not update knowledge item " + id, error);
            } finally {
                this.closeQuietly(connection);
            }
        } finally {
            ConversationRepository.releaseWriterLock(this.database);
        }
    }

    private String whereSql(List<String> terms, boolean favoritesOnly, boolean archivedOnly,
                            String tag) {
        StringBuilder sql = new StringBuilder("WHERE archived = ?");
        if (favoritesOnly) {
            sql.append(" AND favorite = ?");
        }
        if (tag != null && tag.trim().length() > 0) {
            sql.append(" AND LOCATE(?, LOWER(tags_json)) > 0");
        }
        if (terms.size() > 0) {
            sql.append(" AND id IN (").append(this.matchSql(terms.size())).append(')');
        }
        return sql.toString();
    }

    private int bindFilters(PreparedStatement statement, List<String> terms, boolean favoritesOnly,
                            boolean archivedOnly, String tag, int start) throws SQLException {
        int index = start;
        statement.setBoolean(index++, archivedOnly);
        if (favoritesOnly) {
            statement.setBoolean(index++, true);
        }
        if (tag != null && tag.trim().length() > 0) {
            statement.setString(index++, Json.quote(tag.trim()).toLowerCase(Locale.ROOT));
        }
        if (terms.size() > 0) {
            for (int term = 0; term < terms.size(); term++) {
                statement.setString(index++, terms.get(term));
            }
            statement.setInt(index++, terms.size());
        }
        return index;
    }

    private String sortColumn(String sort) {
        if ("title".equalsIgnoreCase(sort)) {
            return "title";
        }
        if ("created".equalsIgnoreCase(sort) || "createdAt".equalsIgnoreCase(sort)) {
            return "created_at";
        }
        if ("source".equalsIgnoreCase(sort) || "sourceType".equalsIgnoreCase(sort)) {
            return "source_type";
        }
        return "updated_at";
    }

    /** Receives items one at a time so a library export never materializes the whole table. */
    public interface ExportSink {
        void accept(KnowledgeItem item);
    }

    /**
     * Streams active items in the same order as {@code listAll}, page by page.
     *
     * <p>Callers that build an export document should append inside the sink instead of
     * collecting the items first.</p>
     */
    public void exportAll(int pageSize, ExportSink sink) {
        if (sink == null) {
            throw new IllegalArgumentException("Export sink is required");
        }
        int size = pageSize > 0 ? pageSize : DEFAULT_EXPORT_PAGE_SIZE;
        int offset = 0;
        while (true) {
            List<KnowledgeItem> page = this.list(false, false, null, "updated", false, size, offset);
            for (int index = 0; index < page.size(); index++) {
                sink.accept(page.get(index));
            }
            if (page.size() < size) {
                return;
            }
            offset += size;
        }
    }

    private void invalidateCaches() {
        synchronized (this.cacheLock) {
            this.cacheVersion++;
            this.tagsCached = false;
            this.cachedTags = null;
            this.countCache.clear();
        }
    }

    /** Reuses one prepared statement per shape and caches term ids for the transaction. */
    private final class IndexWriter {

        private final PreparedStatement postingDelete;
        private final PreparedStatement documentMerge;
        private final PreparedStatement termLookup;
        private final PreparedStatement termInsert;
        private final PreparedStatement postingMerge;
        private final HashMap<String, byte[]> termIds;

        IndexWriter(Connection connection) throws SQLException {
            this.postingDelete = KnowledgeRepository.this.prepare(connection,
                "DELETE FROM search_postings WHERE document_id = ?");
            this.documentMerge = KnowledgeRepository.this.prepare(connection,
                "MERGE INTO search_documents (id, document_type, conversation_id, message_id, "
                + "title, created_at) KEY(id) VALUES (?, 'knowledge', NULL, NULL, ?, ?)");
            this.termLookup = KnowledgeRepository.this.prepare(connection,
                "SELECT id FROM search_terms WHERE term = ?");
            this.termInsert = KnowledgeRepository.this.prepare(connection,
                "INSERT INTO search_terms (id, term) VALUES (?, ?)");
            this.postingMerge = KnowledgeRepository.this.prepare(connection,
                "MERGE INTO search_postings (term_id, document_id, position) "
                + "KEY(term_id, document_id, position) VALUES (?, ?, ?)");
            this.termIds = new HashMap<String, byte[]>();
        }

        void index(KnowledgeItem item) throws SQLException {
            byte[] documentId = KnowledgeRepository.this.bytes(item.getId());
            this.postingDelete.setBytes(1, documentId);
            this.postingDelete.executeUpdate();
            this.documentMerge.setBytes(1, documentId);
            this.documentMerge.setString(2, item.getTitle());
            this.documentMerge.setLong(3, item.getCreatedAt());
            this.documentMerge.executeUpdate();
            StringBuilder content =
                new StringBuilder(item.getTitle()).append(' ').append(item.getText());
            List<String> tags = item.getTags();
            for (int index = 0; index < tags.size(); index++) {
                content.append(' ').append(tags.get(index));
            }
            List<String> terms = KnowledgeRepository.this.tokens(content.toString());
            for (int index = 0; index < terms.size(); index++) {
                byte[] termId = this.termId(terms.get(index));
                this.postingMerge.setBytes(1, termId);
                this.postingMerge.setBytes(2, documentId);
                this.postingMerge.setInt(3, index);
                this.postingMerge.executeUpdate();
            }
        }

        private byte[] termId(String term) throws SQLException {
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
                found = KnowledgeRepository.this.bytes(Ids.newId());
                this.termInsert.setBytes(1, found);
                this.termInsert.setString(2, term);
                this.termInsert.executeUpdate();
            }
            this.termIds.put(term, found);
            return found;
        }

        void close() {
            closeStatement(this.postingDelete);
            closeStatement(this.documentMerge);
            closeStatement(this.termLookup);
            closeStatement(this.termInsert);
            closeStatement(this.postingMerge);
        }
    }

    private static void closeStatement(PreparedStatement statement) {
        if (statement != null) {
            try {
                statement.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original repository error.
            }
        }
    }

    private KnowledgeItem readItem(ResultSet result) throws SQLException {
        KnowledgeItem item = new KnowledgeItem();
        item.setId(this.uuid(result.getBytes(1)));
        item.setTitle(result.getString(2));
        item.setSourceType(result.getString(3));
        item.setSourceId(result.getString(4));
        item.setText(result.getString(5));
        item.setTags(this.tags(result.getString(6)));
        item.setCreatedAt(result.getLong(7));
        item.setUpdatedAt(result.getLong(8));
        item.setFavorite(result.getBoolean(9));
        item.setArchived(result.getBoolean(10));
        return item;
    }

    private String tagsJson(List<String> tags) {
        StringBuilder builder = new StringBuilder();
        builder.append('[');
        for (int index = 0; index < tags.size(); index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(Json.quote(tags.get(index)));
        }
        builder.append(']');
        return builder.toString();
    }

    private List<String> tags(String json) {
        ArrayList<String> result = new ArrayList<String>();
        if (json == null || json.length() == 0) {
            return result;
        }
        try {
            List<String> parsed = Json.elements(json);
            for (int index = 0; index < parsed.size(); index++) {
                result.add(parsed.get(index));
            }
        } catch (IOException error) {
            throw new IllegalStateException("Could not read knowledge tags", error);
        }
        return result;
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
            + "JOIN search_documents d ON d.id = p.document_id "
            + "WHERE d.document_type = 'knowledge' AND t.term IN (" + placeholders.toString() + ") "
            + "GROUP BY p.document_id HAVING COUNT(DISTINCT p.term_id) = ?";
    }

    private List<String> tokens(String text) {
        ArrayList<String> terms = new ArrayList<String>();
        if (text == null) {
            return terms;
        }
        Set<String> unique = new HashSet<String>();
        String lower = text.toLowerCase(Locale.ROOT);
        int start = -1;
        for (int index = 0; index <= lower.length(); index++) {
            boolean wordCharacter = index < lower.length()
                && Character.isLetterOrDigit(lower.charAt(index));
            if (wordCharacter && start < 0) {
                start = index;
            } else if (!wordCharacter && start >= 0) {
                String term = lower.substring(start, index);
                if (term.length() >= 2 && term.length() <= MAX_TERM_LENGTH
                        && !unique.contains(term)) {
                    unique.add(term);
                    terms.add(term);
                    if (terms.size() >= MAX_TERMS_PER_ITEM) {
                        break;
                    }
                }
                start = -1;
            }
        }
        return terms;
    }

    private PreparedStatement prepare(Connection connection, String sql) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setQueryTimeout(TIMEOUT_SECONDS);
        return statement;
    }

    private byte[] bytes(UUID id) {
        if (id == null) {
            return null; // why: a null id has no bytes
        }
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(id.getMostSignificantBits());
        buffer.putLong(id.getLeastSignificantBits());
        return buffer.array();
    }

    private UUID uuid(byte[] bytes) {
        if (bytes == null || bytes.length != 16) {
            return null; // why: only a 16-byte value is a UUID
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    private void rollback(Connection connection) {
        if (connection != null) {
            try {
                connection.rollback();
            } catch (SQLException ignored) {
                // A failed rollback cannot make the failed write succeed.
            }
        }
    }

    /**
     * Closes the connection after a transaction.
     *
     * <p>Auto-commit is deliberately not restored here: setting it back to true could
     * commit a partial transaction when a rollback failed. The pool rolls back and
     * resets session state itself when the connection is checked in.</p>
     */
    private void restoreAndClose(Connection connection) {
        this.closeQuietly(connection);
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
}
