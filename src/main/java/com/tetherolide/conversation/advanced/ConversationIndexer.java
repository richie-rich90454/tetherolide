package com.tetherolide.conversation.advanced;

import com.tetherolide.search.SearchTokenizer;
import com.tetherolide.search.TokenSpan;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** Indexes messages on the caller's connection so imports and branches stay atomic. */
final class ConversationIndexer {

    private ConversationIndexer() {
    }

    /** Adds one message document and its postings inside the caller's transaction. */
    static void index(Connection connection, UUID messageId, UUID conversationId,
            String text, long createdAt) throws SQLException {
        byte[] documentId = AdvancedIds.toBytes(messageId);
        // Old postings are removed first so reindexing never leaves stale terms behind.
        PreparedStatement delete = AdvancedJdbc.prepare(connection,
                "DELETE FROM search_postings WHERE document_id = ?");
        try {
            delete.setBytes(1, documentId);
            delete.executeUpdate();
        } finally {
            delete.close();
        }
        PreparedStatement document = AdvancedJdbc.prepare(connection,
                "MERGE INTO search_documents (id, document_type, conversation_id, message_id, "
                + "title, created_at) KEY(id) VALUES (?, 'message', ?, ?, NULL, ?)");
        try {
            document.setBytes(1, documentId);
            document.setBytes(2, AdvancedIds.toBytes(conversationId));
            document.setBytes(3, documentId);
            document.setLong(4, createdAt);
            document.executeUpdate();
        } finally {
            document.close();
        }
        List<TokenSpan> spans = SearchTokenizer.spans(text);
        PreparedStatement termLookup = AdvancedJdbc.prepare(connection,
                "SELECT id FROM search_terms WHERE term = ?");
        PreparedStatement termInsert = AdvancedJdbc.prepare(connection,
                "INSERT INTO search_terms (id, term) VALUES (?, ?)");
        PreparedStatement postingMerge = AdvancedJdbc.prepare(connection,
                "MERGE INTO search_postings (term_id, document_id, position) "
                + "KEY(term_id, document_id, position) VALUES (?, ?, ?)");
        HashMap<String, byte[]> termIds = new HashMap<String, byte[]>();
        try {
            for (int index = 0; index < spans.size(); index++) {
                TokenSpan span = spans.get(index);
                byte[] termId = termIds.get(span.getTerm());
                if (termId == null) {
                    termId = findOrCreateTerm(termLookup, termInsert, span.getTerm());
                    termIds.put(span.getTerm(), termId);
                }
                postingMerge.setBytes(1, termId);
                postingMerge.setBytes(2, documentId);
                postingMerge.setInt(3, index);
                postingMerge.executeUpdate();
            }
        } finally {
            closeQuietly(termLookup);
            closeQuietly(termInsert);
            closeQuietly(postingMerge);
        }
    }

    private static byte[] findOrCreateTerm(PreparedStatement lookup, PreparedStatement insert,
            String term) throws SQLException {
        lookup.setString(1, term);
        ResultSet result = lookup.executeQuery();
        byte[] found = null;
        if (result.next()) {
            found = result.getBytes(1);
        }
        result.close();
        if (found != null) {
            return found;
        }
        byte[] termId = AdvancedIds.toBytes(UUID.randomUUID());
        insert.setBytes(1, termId);
        insert.setString(2, term);
        // Executed immediately so a later token in this call can find it.
        insert.executeUpdate();
        return termId;
    }

    private static void closeQuietly(PreparedStatement statement) {
        if (statement != null) {
            try {
                statement.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original indexing error.
            }
        }
    }

}
