package com.tetherolide.conversation.advanced;

import com.tetherolide.search.SearchTokenizer;
import com.tetherolide.search.TokenSpan;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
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
        for (int index = 0; index < spans.size(); index++) {
            TokenSpan span = spans.get(index);
            byte[] termId = findOrCreateTerm(connection, span.getTerm());
            PreparedStatement posting = AdvancedJdbc.prepare(connection,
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

    private static byte[] findOrCreateTerm(Connection connection, String term) throws SQLException {
        PreparedStatement lookup = AdvancedJdbc.prepare(connection,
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
        byte[] termId = AdvancedIds.toBytes(UUID.randomUUID());
        PreparedStatement insert = AdvancedJdbc.prepare(connection,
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

}
