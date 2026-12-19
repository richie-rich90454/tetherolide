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

/** Search and inverted-index operations for conversations. */
final class ConversationSearch {

    private final ConversationRepository owner;

    ConversationSearch(ConversationRepository ownerValue) {
        this.owner = ownerValue;
    }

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
                return owner.collectionConversations(collectionId, limit, offset);
            }
            return owner.list(limit, offset, null, pinned, archived);
        }
        List<String> terms = this.tokens(bounded);
        String sql = "SELECT c.id, c.mode, c.title, c.created_at, c.updated_at, c.pinned, "
                + "c.archived, c.metadata_json FROM conversations c"
                + this.conversationSearchWhere(terms, pinned, archived, collectionId)
                + " ORDER BY c.pinned DESC, c.updated_at DESC, c.id LIMIT ? OFFSET ?";
        Connection connection = null;
        try {
            connection = owner.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection, sql);
            try {
                int parameter = this.bindConversationSearch(statement, terms,
                        bounded.trim().toLowerCase(Locale.ROOT), pinned, archived, collectionId);
                statement.setInt(parameter++, limit);
                statement.setInt(parameter, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    conversations.add(owner.readConversation(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not search conversations", error);
        } finally {
            owner.closeQuietly(connection);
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
            connection = owner.database.connection();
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
            owner.closeQuietly(connection);
        }
    }

    /** Trims the query to the readable bound; the remainder is ignored. */
    private static String boundQuery(String query) {
        if (query == null) {
            return "";
        }
        if (query.length() <= ConversationRepository.MAX_QUERY_CHARS) {
            return query;
        }
        return query.substring(0, ConversationRepository.MAX_QUERY_CHARS);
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
    public int searchCount(String query) {
        List<String> terms = this.tokens(query);
        if (terms.size() == 0) {
            return 0;
        }
        String sql = "SELECT COUNT(*) FROM (" + this.matchSql(terms.size()) + ")";
        Connection connection = null;
        try {
            connection = owner.database.connection();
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
            owner.closeQuietly(connection);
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
            connection = owner.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection, sql);
            try {
                this.setSearchParameters(statement, terms, 1);
                statement.setInt(terms.size() + 1, terms.size());
                statement.setInt(terms.size() + 2, limit);
                statement.setInt(terms.size() + 3, Math.max(offset, 0));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    messages.add(owner.readMessage(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not search messages", error);
        } finally {
            owner.closeQuietly(connection);
        }
        return messages;
    }

    public void indexMessage(ChatMessage message) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(owner.database);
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

    void index(Connection connection, ChatMessage message) throws SQLException {
        byte[] documentId = StorageIds.toBytes(message.getId());
        owner.executeWithId(connection, "DELETE FROM search_postings WHERE document_id = ?", message.getId());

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

        List<IndexTerm> terms = indexTokens(message.getText());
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
            ConversationRepository.closeQuietly(lookup);
            ConversationRepository.closeQuietly(insert);
            ConversationRepository.closeQuietly(posting);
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
                if (term.length() >= ConversationRepository.MIN_TERM_LENGTH && !unique.contains(term)) {
                    unique.add(term);
                    terms.add(term);
                }
                start = -1;
            }
        }
        return terms;
    }

    /** Folds accents and case so indexed terms and query terms use the same alphabet. */
    static String normalize(String value) {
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
    static List<IndexTerm> indexTokens(String text) {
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
                if (term.length() >= ConversationRepository.MIN_TERM_LENGTH) {
                    spans.add(new IndexTerm(term, position++));
                }
                start = -1;
            }
        }
        return spans;
    }

    static class IndexTerm {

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
    /** Reuses one prepared statement per statement shape across every message in a batch. */
    static final class BatchWriter {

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
            this.messageInsert.setString(10, ConversationRepository.bounded(message.getModelId(), ConversationRepository.MAX_MODEL_ID_CHARS));
            this.messageInsert.setString(11,
                ConversationRepository.bounded(message.getProviderAccountId(), ConversationRepository.MAX_PROVIDER_ACCOUNT_CHARS));
            this.messageInsert.setLong(12, message.getPromptTokens());
            this.messageInsert.setLong(13, message.getCompletionTokens());
            this.messageInsert.setLong(14, message.getCachedTokens());
            this.messageInsert.setLong(15, message.getLatencyMillis());
            this.messageInsert.setString(16,
                ConversationRepository.bounded(message.getFinishReason(), ConversationRepository.MAX_FINISH_REASON_CHARS));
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
            ConversationRepository.closeQuietly(this.messageInsert);
            ConversationRepository.closeQuietly(this.conversationUpdate);
            ConversationRepository.closeQuietly(this.postingDelete);
            ConversationRepository.closeQuietly(this.documentMerge);
            ConversationRepository.closeQuietly(this.termLookup);
            ConversationRepository.closeQuietly(this.termInsert);
            ConversationRepository.closeQuietly(this.postingMerge);
        }
    }
}
