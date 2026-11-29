package com.tetherolide.conversation.advanced;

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
        List<String> terms = tokens(text);
        for (int index = 0; index < terms.size(); index++) {
            byte[] termId = findOrCreateTerm(connection, terms.get(index));
            PreparedStatement posting = AdvancedJdbc.prepare(connection,
                    "MERGE INTO search_postings (term_id, document_id, position) "
                    + "KEY(term_id, document_id, position) VALUES (?, ?, 0)");
            try {
                posting.setBytes(1, termId);
                posting.setBytes(2, documentId);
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

    // Mirrors ConversationRepository.tokens so imported hits behave like stored hits.
    private static List<String> tokens(String text) {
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
                if (term.length() >= 2 && !unique.contains(term)) {
                    unique.add(term);
                    terms.add(term);
                }
                start = -1;
            }
        }
        return terms;
    }
}
