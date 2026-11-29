package com.tetherolide.knowledge;

import com.tetherolide.domain.Ids;
import com.tetherolide.provider.Json;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Persists knowledge items and indexes their terms in the shared inverted index. */
public final class KnowledgeRepository {

    private static final int MAX_TERMS_PER_ITEM = 2048;
    private static final int MAX_TERM_LENGTH = 256;
    private static final int TIMEOUT_SECONDS = 30;

    private final Database database;
    private final Object writeLock = new Object();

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
        synchronized (this.writeLock) {
            Connection connection = null;
            try {
                connection = this.database.connection();
                connection.setAutoCommit(false);
                this.writeItem(connection, item);
                this.indexItem(connection, item);
                connection.commit();
            } catch (SQLException error) {
                this.rollback(connection);
                throw new IllegalStateException("Could not save knowledge item " + item.getId(), error);
            } finally {
                this.restoreAndClose(connection);
            }
        }
    }

    public KnowledgeItem find(UUID id) {
        if (id == null) {
            return null;
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = this.prepare(connection,
                "SELECT id, title, source_type, source_id, text, tags_json, created_at "
                + "FROM knowledge_entries WHERE id = ?");
            try {
                statement.setBytes(1, this.bytes(id));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return this.readItem(result);
                }
                return null;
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
                "SELECT id, title, source_type, source_id, text, tags_json, created_at "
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
        String sql = "SELECT id, title, source_type, source_id, text, tags_json, created_at "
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

    public int delete(UUID id) {
        if (id == null) {
            return 0;
        }
        synchronized (this.writeLock) {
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
            } catch (SQLException error) {
                this.rollback(connection);
                throw new IllegalStateException("Could not delete knowledge item " + id, error);
            } finally {
                this.restoreAndClose(connection);
            }
            return deleted;
        }
    }

    private void writeItem(Connection connection, KnowledgeItem item) throws SQLException {
        PreparedStatement statement = this.prepare(connection,
            "MERGE INTO knowledge_entries (id, title, source_type, source_id, text, tags_json, "
            + "created_at) KEY(id) VALUES (?, ?, ?, ?, ?, ?, ?)");
        try {
            statement.setBytes(1, this.bytes(item.getId()));
            statement.setString(2, item.getTitle());
            statement.setString(3, item.getSourceType());
            statement.setString(4, item.getSourceId());
            statement.setString(5, item.getText());
            statement.setString(6, this.tagsJson(item.getTags()));
            statement.setLong(7, item.getCreatedAt());
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    private void indexItem(Connection connection, KnowledgeItem item) throws SQLException {
        byte[] documentId = this.bytes(item.getId());
        PreparedStatement clear = this.prepare(connection,
            "DELETE FROM search_postings WHERE document_id = ?");
        try {
            clear.setBytes(1, documentId);
            clear.executeUpdate();
        } finally {
            clear.close();
        }
        PreparedStatement document = this.prepare(connection,
            "MERGE INTO search_documents (id, document_type, conversation_id, message_id, title, "
            + "created_at) KEY(id) VALUES (?, 'knowledge', NULL, NULL, ?, ?)");
        try {
            document.setBytes(1, documentId);
            document.setString(2, item.getTitle());
            document.setLong(3, item.getCreatedAt());
            document.executeUpdate();
        } finally {
            document.close();
        }
        List<String> terms = this.tokens(item.getTitle() + " " + item.getText());
        for (int index = 0; index < terms.size(); index++) {
            byte[] termId = this.termId(connection, terms.get(index));
            PreparedStatement posting = this.prepare(connection,
                "MERGE INTO search_postings (term_id, document_id, position) "
                + "KEY(term_id, document_id, position) VALUES (?, ?, ?)");
            try {
                posting.setBytes(1, termId);
                posting.setBytes(2, documentId);
                posting.setInt(3, index);
                posting.executeUpdate();
            } finally {
                posting.close();
            }
        }
    }

    private byte[] termId(Connection connection, String term) throws SQLException {
        PreparedStatement lookup = this.prepare(connection,
            "SELECT id FROM search_terms WHERE term = ?");
        try {
            lookup.setString(1, term);
            ResultSet result = lookup.executeQuery();
            if (result.next()) {
                return result.getBytes(1);
            }
        } finally {
            lookup.close();
        }
        byte[] created = this.bytes(Ids.newId());
        PreparedStatement insert = this.prepare(connection,
            "INSERT INTO search_terms (id, term) VALUES (?, ?)");
        try {
            insert.setBytes(1, created);
            insert.setString(2, term);
            insert.executeUpdate();
        } finally {
            insert.close();
        }
        return created;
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
            return null;
        }
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(id.getMostSignificantBits());
        buffer.putLong(id.getLeastSignificantBits());
        return buffer.array();
    }

    private UUID uuid(byte[] bytes) {
        if (bytes == null || bytes.length != 16) {
            return null;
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

    private void restoreAndClose(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.setAutoCommit(true);
        } catch (SQLException ignored) {
            // The connection is closed regardless of the driver's state error.
        }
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
