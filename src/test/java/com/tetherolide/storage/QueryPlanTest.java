package com.tetherolide.storage;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Inspects the plans of the hot queries from FULL_PLAN 11.6 on a populated database.
 *
 * <p>Queries with a supporting index must not scan. Queries without one print an
 * explicit FINDING with the exact DDL, and the test proves that DDL removes the scan
 * on its own temporary database (no migration is added here).</p>
 */
public final class QueryPlanTest {

    @TempDir
    Path directory;

    private Database database;
    private Connection connection;
    private byte[] conversationId;

    @BeforeEach
    public void setUp() throws Exception {
        this.database = new Database(this.directory);
        this.database.migrate();
        this.connection = this.database.connection();
        this.seed();
    }

    @AfterEach
    public void tearDown() {
        if (this.connection != null) {
            try {
                this.connection.close();
            } catch (SQLException ignored) {
                // The test database is about to be closed anyway.
            }
        }
        this.database.close();
    }

    @Test
    public void indexedHotQueriesNeverScan() throws Exception {
        // Search postings join.
        String search = this.explain(
                "SELECT p.document_id FROM search_postings p "
                + "JOIN search_terms t ON t.id = p.term_id "
                + "WHERE t.term IN (?) GROUP BY p.document_id "
                + "HAVING COUNT(DISTINCT p.term_id) = 1",
                "term1", null, null);
        assertNoTableScan(search, "SEARCH_TERMS");
        assertNoTableScan(search, "SEARCH_POSTINGS");

        // Message append: the next sequence number.
        String append = this.explain(
                "SELECT COALESCE(MAX(sequence_no), 0) + 1 FROM messages WHERE conversation_id = ?",
                null, this.conversationId, null);
        assertNoTableScan(append, "MESSAGES");

        // Message paging inside one conversation.
        String paging = this.explain(
                "SELECT id, conversation_id, sequence_no FROM messages "
                + "WHERE conversation_id = ? AND sequence_no < ? "
                + "ORDER BY sequence_no DESC LIMIT 20",
                null, this.conversationId, Long.valueOf(2000L));
        assertNoTableScan(paging, "MESSAGES");
    }

    @Test
    public void unsupportedPagingQueriesReportAndValidateTheMissingIndex() throws Exception {
        String conversationSql =
                "SELECT id, mode, title, created_at, updated_at, pinned, archived, metadata_json "
                + "FROM conversations ORDER BY pinned DESC, updated_at DESC, id LIMIT 10 OFFSET 0";
        String conversationPlan = this.explain(conversationSql, null, null, null);
        if (conversationPlan.contains("CONVERSATIONS.tableScan")) {
            String ddl = "CREATE INDEX idx_conversation_paging "
                    + "ON conversations(pinned DESC, updated_at DESC, id)";
            System.out.println("FINDING: conversation paging scans CONVERSATIONS and sorts. "
                    + "Needed DDL: " + ddl + ";");
            // Prove the recommendation on this temporary database only; no migration is added.
            this.execute(ddl);
            Assertions.assertFalse(this.explain(conversationSql, null, null, null)
                            .contains("CONVERSATIONS.tableScan"),
                    "the recommended index did not remove the conversation paging scan");
        }

        String resumableSql =
                "SELECT id, parent_run_id, workspace, provider_account_id, model_id, harness_id, "
                + "task, state, checkpoint_id, created_at, updated_at, metadata_json "
                + "FROM agent_runs WHERE state NOT IN ('COMPLETED', 'FAILED', 'CANCELLED') "
                + "ORDER BY updated_at DESC, id LIMIT 10";
        String resumablePlan = this.explain(resumableSql, null, null, null);
        if (resumablePlan.contains("AGENT_RUNS.tableScan")) {
            String ddl = "CREATE INDEX idx_agent_run_resumable ON agent_runs(updated_at DESC, id)";
            System.out.println("FINDING: resumable runs scan AGENT_RUNS and sort. "
                    + "Needed DDL: " + ddl + ";");
            this.execute(ddl);
            Assertions.assertFalse(this.explain(resumableSql, null, null, null)
                            .contains("AGENT_RUNS.tableScan"),
                    "the recommended index did not remove the resumable-run scan");
        }
    }

    @Test
    public void conversationSearchUsesTheDocumentIndex() throws Exception {
        // The sidebar search: one message document holds every term, or the title does.
        String sql =
                "SELECT c.id FROM conversations c WHERE (EXISTS ("
                + "SELECT 1 FROM search_documents d WHERE d.conversation_id = c.id "
                + "AND d.id IN (SELECT p.document_id FROM search_postings p "
                + "JOIN search_terms t ON t.id = p.term_id WHERE t.term IN (?) "
                + "GROUP BY p.document_id HAVING COUNT(DISTINCT p.term_id) = ?)) "
                + "OR (LOWER(c.title) LIKE ?)) "
                + "ORDER BY c.pinned DESC, c.updated_at DESC, c.id LIMIT 10 OFFSET 0";
        String plan = this.explainConversationSearch(sql, "term1");
        assertNoTableScan(plan, "SEARCH_DOCUMENTS");
        assertNoTableScan(plan, "SEARCH_POSTINGS");
        assertNoTableScan(plan, "SEARCH_TERMS");
    }

    private String explainConversationSearch(String sql, String term) throws SQLException {
        PreparedStatement statement = JdbcSupport.prepare(this.connection, "EXPLAIN " + sql);
        try {
            statement.setString(1, term);
            statement.setInt(2, 1);
            statement.setString(3, "%" + term + "%");
            ResultSet result = statement.executeQuery();
            StringBuilder plan = new StringBuilder();
            while (result.next()) {
                if (plan.length() > 0) {
                    plan.append('\n');
                }
                plan.append(result.getString(1));
            }
            result.close();
            return plan.toString();
        } finally {
            statement.close();
        }
    }

    private String explain(String sql, String term, byte[] conversation, Long beforeSequence)
            throws SQLException {
        PreparedStatement statement = JdbcSupport.prepare(this.connection, "EXPLAIN " + sql);
        try {
            int parameter = 1;
            if (term != null) {
                statement.setString(parameter, term);
                parameter++;
            }
            if (conversation != null) {
                statement.setBytes(parameter, conversation);
                parameter++;
            }
            if (beforeSequence != null) {
                statement.setLong(parameter, beforeSequence.longValue());
            }
            ResultSet result = statement.executeQuery();
            StringBuilder plan = new StringBuilder();
            while (result.next()) {
                if (plan.length() > 0) {
                    plan.append('\n');
                }
                plan.append(result.getString(1));
            }
            result.close();
            return plan.toString();
        } finally {
            statement.close();
        }
    }

    private void execute(String sql) throws SQLException {
        Statement statement = this.connection.createStatement();
        try {
            statement.execute(sql);
        } finally {
            statement.close();
        }
    }

    private static void assertNoTableScan(String plan, String table) {
        Assertions.assertFalse(plan.contains(table + ".tableScan"),
                "expected an index for " + table + " but the plan was:\n" + plan);
    }

    private void seed() throws Exception {
        this.connection.setAutoCommit(false);
        try {
            UUID conversation = UUID.randomUUID();
            this.conversationId = bytes(conversation);
            seedConversations();
            seedMessages();
            seedSearch();
            seedRuns();
            this.connection.commit();
        } finally {
            this.connection.setAutoCommit(true);
        }
    }

    private void seedConversations() throws Exception {
        PreparedStatement conversations = this.connection.prepareStatement(
                "INSERT INTO conversations "
                + "(id, mode, title, created_at, updated_at, pinned, archived) "
                + "VALUES (?, 'chat', ?, ?, ?, ?, FALSE)");
        try {
            for (int index = 0; index < 500; index++) {
                conversations.setBytes(1, index == 0 ? this.conversationId
                        : bytes(UUID.randomUUID()));
                conversations.setString(2, "title " + index);
                conversations.setLong(3, index);
                conversations.setLong(4, index);
                conversations.setBoolean(5, index % 7 == 0);
                conversations.executeUpdate();
            }
        } finally {
            conversations.close();
        }
    }

    private void seedMessages() throws Exception {
        PreparedStatement messages = this.connection.prepareStatement(
                "INSERT INTO messages "
                + "(id, conversation_id, sequence_no, role, content_version, content_json, created_at) "
                + "VALUES (?, ?, ?, 'user', 1, '{}', ?)");
        try {
            for (int index = 0; index < 2500; index++) {
                messages.setBytes(1, bytes(UUID.randomUUID()));
                messages.setBytes(2, this.conversationId);
                messages.setLong(3, index);
                messages.setLong(4, index);
                messages.executeUpdate();
            }
        } finally {
            messages.close();
        }
    }

    private void seedSearch() throws Exception {
        byte[][] termIds = new byte[100][];
        PreparedStatement terms = this.connection.prepareStatement(
                "INSERT INTO search_terms (id, term) VALUES (?, ?)");
        try {
            for (int index = 0; index < termIds.length; index++) {
                termIds[index] = bytes(UUID.randomUUID());
                terms.setBytes(1, termIds[index]);
                terms.setString(2, "term" + index);
                terms.executeUpdate();
            }
        } finally {
            terms.close();
        }

        PreparedStatement documents = this.connection.prepareStatement(
                "INSERT INTO search_documents "
                + "(id, document_type, conversation_id, message_id, created_at) "
                + "VALUES (?, 'message', ?, ?, ?)");
        PreparedStatement postings = this.connection.prepareStatement(
                "INSERT INTO search_postings (term_id, document_id, position) VALUES (?, ?, ?)");
        try {
            for (int index = 0; index < 500; index++) {
                byte[] documentId = bytes(UUID.randomUUID());
                documents.setBytes(1, documentId);
                documents.setBytes(2, this.conversationId);
                documents.setBytes(3, documentId);
                documents.setLong(4, index);
                documents.executeUpdate();
                for (int position = 0; position < 5; position++) {
                    postings.setBytes(1, termIds[(index + position) % termIds.length]);
                    postings.setBytes(2, documentId);
                    postings.setInt(3, position);
                    postings.executeUpdate();
                }
            }
        } finally {
            documents.close();
            postings.close();
        }
    }

    private void seedRuns() throws Exception {
        String[] states = {"RUNNING", "COMPLETED", "FAILED", "CREATED", "CANCELLED"};
        PreparedStatement runs = this.connection.prepareStatement(
                "INSERT INTO agent_runs (id, harness_id, state, created_at, updated_at) "
                + "VALUES (?, 'harness', ?, ?, ?)");
        try {
            for (int index = 0; index < 500; index++) {
                runs.setBytes(1, bytes(UUID.randomUUID()));
                runs.setString(2, states[index % states.length]);
                runs.setLong(3, index);
                runs.setLong(4, index);
                runs.executeUpdate();
            }
        } finally {
            runs.close();
        }
    }

    private static byte[] bytes(UUID id) {
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(id.getMostSignificantBits());
        buffer.putLong(id.getLeastSignificantBits());
        return buffer.array();
    }
}
