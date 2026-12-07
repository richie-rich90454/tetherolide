package com.tetherolide.storage;

import com.tetherolide.usage.UsageRecord;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies the bounded, time-filtered persisted-usage query. */
public final class UsageQueryTest {

    private static final String USAGE_SQL =
        "SELECT r.id, r.model_id, r.created_at, r.metadata_json, "
        + "a.provider_id, a.display_name FROM agent_runs r "
        + "LEFT JOIN provider_accounts a ON a.id = r.provider_account_id "
        + "WHERE r.created_at >= ? ORDER BY r.created_at DESC, r.id LIMIT ?";

    @TempDir
    Path directory;

    private Database database;
    private Connection connection;
    private ConversationRepository conversations;

    @BeforeEach
    public void setUp() throws Exception {
        this.database = new Database(this.directory);
        this.connection = this.database.connection();
        // Why: the usage query only reads these two tables, so the test owns the
        // smallest schema it needs instead of depending on the migration chain.
        this.execute("CREATE TABLE provider_accounts (id BINARY(16) PRIMARY KEY, "
            + "provider_id VARCHAR(128) NOT NULL, display_name VARCHAR(256) NOT NULL, "
            + "auth_type VARCHAR(64) NOT NULL, created_at BIGINT NOT NULL, "
            + "updated_at BIGINT NOT NULL)");
        this.execute("CREATE TABLE agent_runs (id BINARY(16) PRIMARY KEY, "
            + "provider_account_id BINARY(16), model_id VARCHAR(512), "
            + "harness_id VARCHAR(128) NOT NULL, state VARCHAR(32) NOT NULL, "
            + "created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, "
            + "metadata_json CLOB)");
        this.conversations = new ConversationRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        if (this.connection != null) {
            try {
                this.connection.close();
            } catch (SQLException ignored) {
                // The database is about to close anyway.
            }
        }
        this.database.close();
    }

    @Test
    public void returnsNewestFirstWithinTheTimeRangeAndLimit() throws Exception {
        insertRun(1000L, "model-a", null, usage(10, 1, 0, 0, 1));
        insertRun(2000L, "model-a", null, usage(20, 2, 0, 0, 1));
        insertRun(3000L, "model-b", null, usage(30, 3, 0, 0, 1));

        List<UsageRecord> all = this.conversations.usageRecords(0L, 10);
        Assertions.assertEquals(3, all.size());
        Assertions.assertEquals(3000L, all.get(0).getCreatedAt());
        Assertions.assertEquals(1000L, all.get(2).getCreatedAt());

        List<UsageRecord> bounded = this.conversations.usageRecords(0L, 2);
        Assertions.assertEquals(2, bounded.size());
        Assertions.assertEquals(3000L, bounded.get(0).getCreatedAt());
        Assertions.assertEquals(2000L, bounded.get(1).getCreatedAt());

        List<UsageRecord> ranged = this.conversations.usageRecords(1500L, 10);
        Assertions.assertEquals(2, ranged.size());
        Assertions.assertEquals(2000L, ranged.get(1).getCreatedAt());
    }

    @Test
    public void nonPositiveLimitTouchesNothing() throws Exception {
        insertRun(1000L, "model-a", null, usage(10, 1, 0, 0, 1));
        Assertions.assertEquals(0, this.conversations.usageRecords(0L, 0).size());
        Assertions.assertEquals(0, this.conversations.usageRecords(0L, -5).size());
    }

    @Test
    public void emptyDatabaseYieldsNoRecords() {
        Assertions.assertEquals(0, this.conversations.usageRecords(0L, 10).size());
    }

    @Test
    public void joinsProviderAccountAndParsesUsageMetadata() throws Exception {
        UUID accountId = UUID.randomUUID();
        insertAccount(accountId, "openai", "OpenAI");
        insertRun(1000L, "gpt-4", accountId, usage(120, 30, 50, 10, 2));

        List<UsageRecord> records = this.conversations.usageRecords(0L, 10);
        Assertions.assertEquals(1, records.size());
        UsageRecord record = records.get(0);
        Assertions.assertEquals("OpenAI", record.getProviderLabel());
        Assertions.assertEquals("gpt-4", record.getModelLabel());
        Assertions.assertEquals(2L, record.getRequests());
        Assertions.assertEquals(120L, record.getPromptTokens());
        Assertions.assertEquals(30L, record.getCompletionTokens());
        Assertions.assertEquals(50L, record.getCachedTokens());
        Assertions.assertEquals(10L, record.getCacheCreationTokens());
        Assertions.assertEquals(60L, record.getUncachedTokens());
        Assertions.assertEquals(150L, record.getTotalTokens());
    }

    @Test
    public void providerJoinUsesItsPrimaryKeyAndTheRunScanIsDocumented() throws Exception {
        String plan = this.explain();
        Assertions.assertFalse(plan.contains("PROVIDER_ACCOUNTS.tableScan"),
            "the provider account join must use its primary key, plan was:\n" + plan);
        if (plan.contains("AGENT_RUNS.tableScan")) {
            String ddl = "CREATE INDEX idx_agent_run_usage ON agent_runs(created_at DESC, id)";
            System.out.println("FINDING: usage query scans AGENT_RUNS because no index "
                + "covers created_at. Needed DDL: " + ddl + ";");
            execute(ddl);
            Assertions.assertFalse(this.explain().contains("AGENT_RUNS.tableScan"),
                "the recommended index did not remove the usage scan");
        }
    }

    private String explain() throws SQLException {
        PreparedStatement statement = JdbcSupport.prepare(this.connection, "EXPLAIN " + USAGE_SQL);
        try {
            statement.setLong(1, 0L);
            statement.setInt(2, 100);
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

    private void insertAccount(UUID id, String providerId, String displayName)
            throws SQLException {
        PreparedStatement statement = this.connection.prepareStatement(
            "INSERT INTO provider_accounts (id, provider_id, display_name, auth_type, "
            + "created_at, updated_at) VALUES (?, ?, ?, 'apiKey', 0, 0)");
        try {
            statement.setBytes(1, bytes(id));
            statement.setString(2, providerId);
            statement.setString(3, displayName);
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    private void insertRun(long createdAt, String modelId, UUID accountId, String metadata)
            throws SQLException {
        PreparedStatement statement = this.connection.prepareStatement(
            "INSERT INTO agent_runs (id, provider_account_id, model_id, harness_id, state, "
            + "created_at, updated_at, metadata_json) "
            + "VALUES (?, ?, ?, 'native', 'COMPLETED', ?, ?, ?)");
        try {
            statement.setBytes(1, bytes(UUID.randomUUID()));
            statement.setBytes(2, accountId == null ? null : bytes(accountId));
            statement.setString(3, modelId);
            statement.setLong(4, createdAt);
            statement.setLong(5, createdAt);
            statement.setString(6, metadata);
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    private static String usage(long prompt, long completion, long cached,
                                long cacheCreation, long calls) {
        String usage = "{\"prompt\":" + prompt + ",\"completion\":" + completion
            + ",\"cached\":" + cached + ",\"cacheCreation\":" + cacheCreation
            + ",\"calls\":" + calls + "}";
        return "{\"usage_v1\":\"" + usage.replace("\"", "\\\"") + "\"}";
    }

    private static byte[] bytes(UUID id) {
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(id.getMostSignificantBits());
        buffer.putLong(id.getLeastSignificantBits());
        return buffer.array();
    }
}
