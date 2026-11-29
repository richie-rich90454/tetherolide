package com.tetherolide.search;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.storage.Database;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** Incrementally maintains the inverted index for one message or a page of messages. */
public final class IndexUpdater {

    private static final int QUERY_TIMEOUT_SECONDS = 30;

    private final Database database;

    public IndexUpdater(Database database) {
        this.database = database;
    }

    public void reindex(ChatMessage message) {
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(message);
        this.reindex(messages);
    }

    public void reindex(List<ChatMessage> messages) {
        if (messages == null || messages.size() == 0) {
            return;
        }
        Connection connection = null;
        boolean originalAutoCommit = true;
        try {
            connection = this.database.connection();
            originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            for (int index = 0; index < messages.size(); index++) {
                this.writeDocument(connection, messages.get(index));
            }
            connection.commit();
        } catch (SQLException error) {
            if (connection != null) {
                try {
                    connection.rollback();
                } catch (SQLException ignored) {
                    // A failed rollback cannot make the transaction succeed.
                }
            }
            throw new IllegalStateException("Could not update the search index", error);
        } finally {
            if (connection != null) {
                try {
                    connection.setAutoCommit(originalAutoCommit);
                } catch (SQLException ignored) {
                    // The pool discards the connection state on close.
                }
                try {
                    connection.close();
                } catch (SQLException ignored) {
                    // A failed close must not hide the original error.
                }
            }
        }
    }

    private void writeDocument(Connection connection, ChatMessage message) throws SQLException {
        byte[] documentId = SearchIds.toBytes(message.getId());
        // Stale postings are removed first so a reindex never leaves old terms behind.
        this.deletePostings(connection, documentId);
        this.mergeDocument(connection, message, documentId);

        List<TokenSpan> spans = SearchTokenizer.spans(message.getText());
        HashMap<String, byte[]> termIds = new HashMap<String, byte[]>();
        for (int position = 0; position < spans.size(); position++) {
            String term = spans.get(position).getTerm();
            byte[] termId = termIds.get(term);
            if (termId == null) {
                termId = this.findOrCreateTerm(connection, term);
                termIds.put(term, termId);
            }
            this.insertPosting(connection, termId, documentId, position);
        }
    }

    private byte[] findOrCreateTerm(Connection connection, String term) throws SQLException {
        PreparedStatement lookup = prepare(connection, "SELECT id FROM search_terms WHERE term = ?");
        try {
            lookup.setString(1, term);
            ResultSet result = lookup.executeQuery();
            if (result.next()) {
                return result.getBytes(1);
            }
        } finally {
            lookup.close();
        }
        byte[] termId = SearchIds.toBytes(UUID.randomUUID());
        PreparedStatement insert = prepare(connection,
                "INSERT INTO search_terms (id, term) VALUES (?, ?)");
        try {
            insert.setBytes(1, termId);
            insert.setString(2, term);
            insert.executeUpdate();
        } finally {
            insert.close();
        }
        return termId;
    }

    private void deletePostings(Connection connection, byte[] documentId) throws SQLException {
        PreparedStatement statement = prepare(connection,
                "DELETE FROM search_postings WHERE document_id = ?");
        try {
            statement.setBytes(1, documentId);
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    private void mergeDocument(Connection connection, ChatMessage message, byte[] documentId)
            throws SQLException {
        PreparedStatement statement = prepare(connection,
                "MERGE INTO search_documents (id, document_type, conversation_id, message_id, "
                + "title, created_at) KEY(id) VALUES (?, 'message', ?, ?, NULL, ?)");
        try {
            statement.setBytes(1, documentId);
            statement.setBytes(2, SearchIds.toBytes(message.getConversationId()));
            statement.setBytes(3, documentId);
            statement.setLong(4, message.getCreatedAt());
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    private void insertPosting(Connection connection, byte[] termId, byte[] documentId, int position)
            throws SQLException {
        PreparedStatement statement = prepare(connection,
                "INSERT INTO search_postings (term_id, document_id, position) VALUES (?, ?, ?)");
        try {
            statement.setBytes(1, termId);
            statement.setBytes(2, documentId);
            statement.setInt(3, position);
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    private static PreparedStatement prepare(Connection connection, String sql) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
        return statement;
    }
}
