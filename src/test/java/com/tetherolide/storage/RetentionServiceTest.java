package com.tetherolide.storage;

import com.tetherolide.domain.AgentState;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Dry-run honesty, caps, pinning, active runs, backups and settings round-trip. */
public final class RetentionServiceTest {

    private static final long AGE_DAYS = 30L;
    private static final long OLD_MILLIS =
        System.currentTimeMillis() - 60L * 24L * 60L * 60L * 1000L;

    @TempDir
    Path directory;

    private Database database;
    private SettingRepository settings;
    private RetentionService retention;

    @BeforeEach
    public void setUp() throws Exception {
        this.database = new Database(this.directory.resolve("database"));
        this.database.migrate();
        this.settings = new SettingRepository(this.database);
        this.retention = new RetentionService(this.database, this.settings, this.directory);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    @Test
    public void dryRunReportsExactCountsAndChangesNothing() throws Exception {
        UUID conversation = insertConversation(false, OLD_MILLIS);
        insertMessage(conversation, 1L, OLD_MILLIS);
        insertMessage(conversation, 2L, OLD_MILLIS);
        UUID run = insertRun(AgentState.COMPLETED, OLD_MILLIS);
        insertEvent(run, OLD_MILLIS);
        insertEvent(run, OLD_MILLIS);
        insertCheckpoint(run, 1L, OLD_MILLIS);
        Path crash = createCrashReport(OLD_MILLIS);
        Path oldestBackup = createBackup("backup-100", OLD_MILLIS);
        Path newestBackup = createBackup("backup-200", OLD_MILLIS);

        RetentionService.Report report =
            this.retention.dryRun((int) AGE_DAYS, false, RetentionService.DEFAULT_CAP, null);

        Assertions.assertTrue(report.isDryRun());
        Assertions.assertEquals(1, report.getConversations());
        Assertions.assertEquals(2, report.getMessages());
        Assertions.assertEquals(2, report.getAgentEvents());
        Assertions.assertEquals(1, report.getAgentCheckpoints());
        Assertions.assertEquals(1, report.getCrashReports());
        Assertions.assertEquals(1, report.getBackups());
        Assertions.assertFalse(report.isCheckpointed());

        Assertions.assertEquals(1, countRows("conversations"));
        Assertions.assertEquals(2, countRows("messages"));
        Assertions.assertEquals(2, countRows("agent_events"));
        Assertions.assertEquals(1, countRows("agent_checkpoints"));
        Assertions.assertTrue(Files.exists(crash));
        Assertions.assertTrue(Files.isDirectory(oldestBackup));
        Assertions.assertTrue(Files.isDirectory(newestBackup));
    }

    @Test
    public void applyDeletesExactlyWhatTheDryRunReported() throws Exception {
        UUID conversation = insertConversation(false, OLD_MILLIS);
        insertMessage(conversation, 1L, OLD_MILLIS);
        insertMessage(conversation, 2L, OLD_MILLIS);
        UUID run = insertRun(AgentState.COMPLETED, OLD_MILLIS);
        insertEvent(run, OLD_MILLIS);
        insertEvent(run, OLD_MILLIS);
        insertCheckpoint(run, 1L, OLD_MILLIS);
        Path crash = createCrashReport(OLD_MILLIS);
        Path oldestBackup = createBackup("backup-100", OLD_MILLIS);
        Path newestBackup = createBackup("backup-200", OLD_MILLIS);

        RetentionService.Report dry =
            this.retention.dryRun((int) AGE_DAYS, false, RetentionService.DEFAULT_CAP, null);
        RetentionService.Report applied =
            this.retention.apply((int) AGE_DAYS, false, RetentionService.DEFAULT_CAP, null);

        Assertions.assertEquals(dry.getConversations(), applied.getConversations());
        Assertions.assertEquals(dry.getMessages(), applied.getMessages());
        Assertions.assertEquals(dry.getAgentEvents(), applied.getAgentEvents());
        Assertions.assertEquals(dry.getAgentCheckpoints(), applied.getAgentCheckpoints());
        Assertions.assertEquals(dry.getCrashReports(), applied.getCrashReports());
        Assertions.assertEquals(dry.getBackups(), applied.getBackups());

        Assertions.assertEquals(0, countRows("conversations"));
        Assertions.assertEquals(0, countRows("messages"));
        Assertions.assertEquals(0, countRows("agent_events"));
        Assertions.assertEquals(0, countRows("agent_checkpoints"));
        Assertions.assertEquals(1, countRows("agent_runs"), "run rows are kept");
        Assertions.assertFalse(Files.exists(crash));
        Assertions.assertFalse(Files.isDirectory(oldestBackup));
        Assertions.assertTrue(Files.isDirectory(newestBackup), "newest backup must survive");
    }

    @Test
    public void pinnedConversationsAreKeptUnlessIncluded() throws Exception {
        UUID pinned = insertConversation(true, OLD_MILLIS);
        insertConversation(false, OLD_MILLIS);

        RetentionService.Report defaultRun =
            this.retention.apply((int) AGE_DAYS, false, RetentionService.DEFAULT_CAP, null);
        Assertions.assertEquals(1, defaultRun.getConversations());
        Assertions.assertNotNull(findConversation(pinned));

        RetentionService.Report included =
            this.retention.apply((int) AGE_DAYS, true, RetentionService.DEFAULT_CAP, null);
        Assertions.assertEquals(1, included.getConversations());
        Assertions.assertNull(findConversation(pinned));
    }

    @Test
    public void capBoundsOneRunAndIsReported() throws Exception {
        for (int index = 0; index < 5; index++) {
            insertConversation(false, OLD_MILLIS);
        }

        RetentionService.Report dry =
            this.retention.dryRun((int) AGE_DAYS, false, 2, null);
        Assertions.assertEquals(2, dry.getConversations());
        Assertions.assertTrue(dry.isCapped());

        RetentionService.Report applied =
            this.retention.apply((int) AGE_DAYS, false, 2, null);
        Assertions.assertEquals(2, applied.getConversations());
        Assertions.assertTrue(applied.isCapped());
        Assertions.assertEquals(3, countRows("conversations"));
    }

    @Test
    public void activeRunsKeepTheirEventsAndTheNewestBackupSurvives() throws Exception {
        UUID active = insertRun(AgentState.EXECUTING, OLD_MILLIS);
        insertEvent(active, OLD_MILLIS);
        insertCheckpoint(active, 1L, OLD_MILLIS);
        UUID finished = insertRun(AgentState.COMPLETED, OLD_MILLIS);
        insertEvent(finished, OLD_MILLIS);
        insertCheckpoint(finished, 1L, OLD_MILLIS);
        Path oldestBackup = createBackup("backup-100", OLD_MILLIS);
        Path newestBackup = createBackup("backup-200", OLD_MILLIS);

        RetentionService.Report report =
            this.retention.apply((int) AGE_DAYS, false, RetentionService.DEFAULT_CAP, null);

        Assertions.assertEquals(1, report.getAgentEvents());
        Assertions.assertEquals(1, report.getAgentCheckpoints());
        Assertions.assertEquals(1, countRows("agent_events"));
        Assertions.assertEquals(1, countRows("agent_checkpoints"));
        Assertions.assertEquals(1, countEventsForRun(active));
        Assertions.assertEquals(0, countEventsForRun(finished));
        Assertions.assertFalse(Files.isDirectory(oldestBackup));
        Assertions.assertTrue(Files.isDirectory(newestBackup));
    }

    @Test
    public void neverMeansKeepEverything() throws Exception {
        insertConversation(false, OLD_MILLIS);
        createCrashReport(OLD_MILLIS);

        RetentionService.Report report = this.retention.apply(0, false, 100, null);

        Assertions.assertEquals(0, report.totalDatabaseRows());
        Assertions.assertEquals(0, report.getCrashReports());
        Assertions.assertEquals(1, countRows("conversations"));
    }

    @Test
    public void settingsRoundTripAndMalformedValuesFallBackToNever() throws Exception {
        this.retention.saveSettings(90, true);
        RetentionService reloaded =
            new RetentionService(this.database, this.settings, this.directory);
        Assertions.assertEquals(90, reloaded.ageDays());
        Assertions.assertTrue(reloaded.includePinned());

        this.settings.put(RetentionService.AGE_DAYS_KEY, "not-a-number");
        Assertions.assertEquals(0, reloaded.ageDays());

        this.retention.saveSettings(-5, false);
        Assertions.assertEquals(0, reloaded.ageDays());
        Assertions.assertFalse(reloaded.includePinned());
    }

    private UUID insertConversation(boolean pinned, long updatedAt) throws SQLException {
        UUID id = UUID.randomUUID();
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO conversations (id, mode, title, created_at, updated_at, pinned, "
                + "archived, metadata_json) VALUES (?, ?, ?, ?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                statement.setString(2, "chat");
                statement.setString(3, "Old conversation");
                statement.setLong(4, updatedAt);
                statement.setLong(5, updatedAt);
                statement.setBoolean(6, pinned);
                statement.setBoolean(7, false);
                statement.setString(8, null);
                statement.executeUpdate();
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
        return id;
    }

    private void insertMessage(UUID conversationId, long sequence, long createdAt)
            throws SQLException {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO messages (id, conversation_id, sequence_no, parent_message_id, "
                + "role, text, content_version, content_json, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(UUID.randomUUID()));
                statement.setBytes(2, StorageIds.toBytes(conversationId));
                statement.setLong(3, sequence);
                statement.setBytes(4, null);
                statement.setString(5, "user");
                statement.setString(6, "hello");
                statement.setInt(7, 1);
                statement.setString(8, "{}");
                statement.setLong(9, createdAt);
                statement.executeUpdate();
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private UUID insertRun(AgentState state, long updatedAt) throws SQLException {
        UUID id = UUID.randomUUID();
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO agent_runs (id, harness_id, state, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                statement.setString(2, "native");
                statement.setString(3, state.name());
                statement.setLong(4, updatedAt);
                statement.setLong(5, updatedAt);
                statement.executeUpdate();
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
        return id;
    }

    private void insertEvent(UUID runId, long createdAt) throws SQLException {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO agent_events (id, run_id, sequence_no, event_type, event_version, "
                + "payload_json, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(UUID.randomUUID()));
                statement.setBytes(2, StorageIds.toBytes(runId));
                statement.setLong(3, nextEventSequence(connection, runId));
                statement.setString(4, "step");
                statement.setInt(5, 1);
                statement.setString(6, "{}");
                statement.setLong(7, createdAt);
                statement.executeUpdate();
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private long nextEventSequence(Connection connection, UUID runId) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
            "SELECT COALESCE(MAX(sequence_no), 0) + 1 FROM agent_events WHERE run_id = ?");
        try {
            statement.setBytes(1, StorageIds.toBytes(runId));
            ResultSet result = statement.executeQuery();
            if (result.next()) {
                return result.getLong(1);
            }
            return 1L;
        } finally {
            statement.close();
        }
    }

    private void insertCheckpoint(UUID runId, long sequence, long createdAt) throws SQLException {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO agent_checkpoints (id, run_id, sequence_no, state_json, created_at) "
                + "VALUES (?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(UUID.randomUUID()));
                statement.setBytes(2, StorageIds.toBytes(runId));
                statement.setLong(3, sequence);
                statement.setString(4, "{}");
                statement.setLong(5, createdAt);
                statement.executeUpdate();
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private Path createCrashReport(long timeMillis) throws Exception {
        Path folder = this.directory.resolve("crashes");
        Files.createDirectories(folder);
        Path report = folder.resolve("crash-20200101-000000-000.txt");
        Files.write(report, "tetherolide crash report\n".getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(report, FileTime.fromMillis(timeMillis));
        return report;
    }

    private Path createBackup(String name, long timeMillis) throws Exception {
        Path backup = this.directory.resolve("backups").resolve(name);
        Files.createDirectories(backup);
        Files.write(backup.resolve("manifest.txt"), "hash  database.sql\n"
            .getBytes(StandardCharsets.UTF_8));
        Files.write(backup.resolve("database.sql"), "SELECT 1;\n"
            .getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(backup.resolve("manifest.txt"), FileTime.fromMillis(timeMillis));
        Files.setLastModifiedTime(backup.resolve("database.sql"), FileTime.fromMillis(timeMillis));
        Files.setLastModifiedTime(backup, FileTime.fromMillis(timeMillis));
        return backup;
    }

    private int countRows(String table) throws SQLException {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM " + table);
            try {
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return result.getInt(1);
                }
                return 0;
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private int countEventsForRun(UUID runId) throws SQLException {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM agent_events WHERE run_id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(runId));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return result.getInt(1);
                }
                return 0;
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private UUID findConversation(UUID id) throws SQLException {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                "SELECT id FROM conversations WHERE id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return StorageIds.fromBytes(result.getBytes(1));
                }
                return null;
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }
}
