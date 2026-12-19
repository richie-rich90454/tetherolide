package com.tetherolide.storage;

import com.tetherolide.diagnostics.CrashReport;
import com.tetherolide.diagnostics.CrashReporter;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Bounded, single-transaction pruning of local data older than a configured age.
 *
 * <p>Conversations are deleted whole (their messages and index rows cascade), agent
 * events and checkpoints are pruned for finished runs while the run rows stay, and
 * crash reports plus rotated backups are removed through their existing file APIs.
 * Active agent runs and the newest valid backup are always preserved.</p>
 */
public final class RetentionService {

    /** Age in days; zero or less means keep everything forever. */
    public static final String AGE_DAYS_KEY = "retention.ageDays";
    /** Whether pinned conversations are pruned too. */
    public static final String INCLUDE_PINNED_KEY = "retention.includePinned";
    /** Hard cap for rows removed in one operation. */
    public static final int DEFAULT_CAP = 1000;
    /** A delete this large is followed by an H2 checkpoint. */
    public static final int CHECKPOINT_THRESHOLD = 500;

    private static final long MILLIS_PER_DAY = 86400000L;
    private static final String BACKUP_PREFIX = "backup-";
    private static final String MANIFEST_NAME = "manifest.txt";
    private static final String DATABASE_SQL = "database.sql";
    private static final String TERMINAL_STATES =
        "('COMPLETED', 'FAILED', 'CANCELLED')";
    private static final int PROGRESS_STEP = 50;

    /** Receives coarse progress while one retention operation runs. */
    public interface Progress {
        void update(String phase, int completed, int total);
    }

    /** Whether a retention pass deletes or only reports. */
    enum Mode {
        DRY_RUN,
        APPLY
    }

    /** Exact counts for one dry run or apply, plus whether the cap stopped it. */
    public static final class Report {

        private final boolean dryRun;
        private final int ageDays;
        private final boolean includePinned;
        private final int cap;
        private int conversations;
        private int messages;
        private int agentEvents;
        private int agentCheckpoints;
        private int crashReports;
        private int backups;
        private int failedFiles;
        private boolean capped;
        private boolean checkpointed;

        Report(Mode mode, int ageDaysValue, boolean includePinnedValue, int capValue) {
            this.dryRun = mode == Mode.DRY_RUN;
            this.ageDays = ageDaysValue;
            this.includePinned = includePinnedValue;
            this.cap = capValue;
        }

        public boolean isDryRun() {
            return this.dryRun;
        }

        public int getAgeDays() {
            return this.ageDays;
        }

        public boolean isIncludePinned() {
            return this.includePinned;
        }

        public int getCap() {
            return this.cap;
        }

        public int getConversations() {
            return this.conversations;
        }

        public int getMessages() {
            return this.messages;
        }

        public int getAgentEvents() {
            return this.agentEvents;
        }

        public int getAgentCheckpoints() {
            return this.agentCheckpoints;
        }

        public int getCrashReports() {
            return this.crashReports;
        }

        public int getBackups() {
            return this.backups;
        }

        public int getFailedFiles() {
            return this.failedFiles;
        }

        public boolean isCapped() {
            return this.capped;
        }

        public boolean isCheckpointed() {
            return this.checkpointed;
        }

        /** Conversations, their messages, events and checkpoints removed from the database. */
        public int totalDatabaseRows() {
            return this.conversations + this.messages + this.agentEvents + this.agentCheckpoints;
        }

        /** One honest line a person can check against the data directory. */
        public String describe() {
            if (this.totalDatabaseRows() == 0 && this.crashReports == 0 && this.backups == 0) {
                return this.dryRun
                    ? "Dry run: nothing is older than " + this.ageDays + " days."
                    : "Nothing was deleted.";
            }
            StringBuilder text = new StringBuilder();
            text.append(this.dryRun ? "Dry run: would delete " : "Deleted ");
            text.append(this.conversations).append(" conversation(s) with ")
                .append(this.messages).append(" message(s), ")
                .append(this.agentEvents).append(" agent event(s), ")
                .append(this.agentCheckpoints).append(" checkpoint(s), ")
                .append(this.crashReports).append(" crash report(s) and ")
                .append(this.backups).append(" backup(s).");
            if (this.capped) {
                text.append(" Stopped at the cap of ").append(this.cap).append(" row(s).");
            }
            if (this.checkpointed) {
                text.append(" Database checkpointed.");
            }
            if (this.failedFiles > 0) {
                text.append(" ").append(this.failedFiles)
                    .append(" file(s) could not be removed.");
            }
            return text.toString();
        }
    }

    private final Database database;
    private final SettingRepository settings;
    private final CrashReporter crashReporter;
    private final Path backupsDirectory;

    public RetentionService(Database databaseValue, SettingRepository settingsValue,
                            Path dataDirectory) {
        if (dataDirectory == null) {
            throw new IllegalArgumentException("Data directory is required");
        }
        this.database = databaseValue;
        this.settings = settingsValue;
        this.crashReporter = new CrashReporter(dataDirectory);
        this.backupsDirectory = dataDirectory.resolve("backups");
    }

    /** Configured age in days; a malformed or missing value means never. */
    public int ageDays() {
        String value = this.settings.get(AGE_DAYS_KEY, "0");
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed < 0 ? 0 : parsed;
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    public boolean includePinned() {
        return Boolean.parseBoolean(this.settings.get(INCLUDE_PINNED_KEY, "false").trim());
    }

    /** Persists the two retention choices so the section reopens where it was left. */
    public void saveSettings(int ageDays, boolean includePinnedValue) {
        int safeAge = ageDays < 0 ? 0 : ageDays;
        this.settings.put(AGE_DAYS_KEY, Integer.toString(safeAge));
        this.settings.put(INCLUDE_PINNED_KEY, Boolean.toString(includePinnedValue));
    }

    /** Counts exactly what {@link #apply} would delete, changing nothing. */
    public Report dryRun(int ageDays, boolean includePinnedValue, int cap, Progress progress) {
        return this.run(Mode.DRY_RUN, ageDays, includePinnedValue, cap, progress);
    }

    /** Deletes exactly what a dry run with the same arguments reports. */
    public Report apply(int ageDays, boolean includePinnedValue, int cap, Progress progress) {
        return this.run(Mode.APPLY, ageDays, includePinnedValue, cap, progress);
    }

    private Report run(Mode mode, int ageDays, boolean includePinnedValue,
                       int cap, Progress progress) {
        int safeCap = cap < 1 ? 1 : cap;
        Report report = new Report(mode, ageDays, includePinnedValue, safeCap);
        if (ageDays <= 0) {
            return report;
        }
        long cutoff = System.currentTimeMillis() - ageDays * MILLIS_PER_DAY;
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            Connection connection = transaction.connection();
            int remaining = safeCap;
            remaining = this.pruneConversations(connection, report, cutoff, remaining, progress);
            remaining = this.pruneEvents(connection, report, cutoff, remaining, progress);
            this.pruneCheckpoints(connection, report, cutoff, remaining, progress);
            if (mode == Mode.DRY_RUN) {
                transaction.rollback();
            } else {
                transaction.commit();
            }
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not prune stored data: " + error.getMessage(),
                error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
        this.pruneCrashReports(report, cutoff, safeCap);
        this.pruneBackups(report, cutoff, safeCap);
        if (mode == Mode.APPLY && report.totalDatabaseRows() >= CHECKPOINT_THRESHOLD) {
            report.checkpointed = this.checkpoint();
        }
        return report;
    }

    private int pruneConversations(Connection connection, Report report, long cutoff,
                                   int remaining, Progress progress) throws SQLException {
        String sql = "SELECT c.id, "
            + "(SELECT COUNT(*) FROM messages m WHERE m.conversation_id = c.id) "
            + "FROM conversations c WHERE c.updated_at < ?";
        if (!report.includePinned) {
            sql = sql + " AND c.pinned = FALSE";
        }
        sql = sql + " ORDER BY c.updated_at, c.id";
        ArrayList<UUID> ids = new ArrayList<UUID>();
        int used = 0;
        int messageCount = 0;
        PreparedStatement statement = JdbcSupport.prepare(connection, sql);
        try {
            statement.setLong(1, cutoff);
            ResultSet result = statement.executeQuery();
            while (result.next()) {
                UUID id = StorageIds.fromBytes(result.getBytes(1));
                int messages = result.getInt(2);
                int cost = 1 + messages;
                if (cost > remaining - used) {
                    report.capped = true;
                    break;
                }
                ids.add(id);
                messageCount += messages;
                used += cost;
            }
        } finally {
            statement.close();
        }
        if (ids.size() == 0) {
            return remaining;
        }
        report.conversations += ids.size();
        report.messages += messageCount;
        if (report.dryRun) {
            return remaining - used;
        }
        PreparedStatement documents = JdbcSupport.prepare(connection,
            "DELETE FROM search_documents WHERE conversation_id = ?");
        PreparedStatement conversations = JdbcSupport.prepare(connection,
            "DELETE FROM conversations WHERE id = ?");
        try {
            for (int index = 0; index < ids.size(); index++) {
                documents.setBytes(1, StorageIds.toBytes(ids.get(index)));
                documents.executeUpdate();
                conversations.setBytes(1, StorageIds.toBytes(ids.get(index)));
                conversations.executeUpdate();
                reportProgress(progress, "Deleting conversations", index + 1, ids.size());
            }
        } finally {
            documents.close();
            conversations.close();
        }
        PreparedStatement terms = JdbcSupport.prepare(connection,
            "DELETE FROM search_terms WHERE NOT EXISTS "
            + "(SELECT 1 FROM search_postings p WHERE p.term_id = search_terms.id)");
        try {
            terms.executeUpdate();
        } finally {
            terms.close();
        }
        return remaining - used;
    }

    private int pruneEvents(Connection connection, Report report, long cutoff,
                            int remaining, Progress progress) throws SQLException {
        String sql = "SELECT e.id FROM agent_events e JOIN agent_runs r ON r.id = e.run_id "
            + "WHERE r.updated_at < ? AND r.state IN " + TERMINAL_STATES
            + " ORDER BY e.created_at, e.id LIMIT ?";
        ArrayList<UUID> ids = this.selectIds(connection, sql, cutoff, remaining, report);
        report.agentEvents += ids.size();
        if (!report.dryRun && ids.size() > 0) {
            this.deleteByIds(connection, "agent_events", ids,
                "Deleting agent events", progress);
        }
        return remaining - ids.size();
    }

    private int pruneCheckpoints(Connection connection, Report report, long cutoff,
                                 int remaining, Progress progress) throws SQLException {
        String sql = "SELECT c.id FROM agent_checkpoints c JOIN agent_runs r ON r.id = c.run_id "
            + "WHERE r.updated_at < ? AND r.state IN " + TERMINAL_STATES
            + " ORDER BY c.created_at, c.id LIMIT ?";
        ArrayList<UUID> ids = this.selectIds(connection, sql, cutoff, remaining, report);
        report.agentCheckpoints += ids.size();
        if (!report.dryRun && ids.size() > 0) {
            this.deleteByIds(connection, "agent_checkpoints", ids,
                "Deleting checkpoints", progress);
        }
        return remaining - ids.size();
    }

    private ArrayList<UUID> selectIds(Connection connection, String sql, long cutoff,
                                      int remaining, Report report) throws SQLException {
        ArrayList<UUID> ids = new ArrayList<UUID>();
        PreparedStatement statement = JdbcSupport.prepare(connection, sql);
        try {
            statement.setLong(1, cutoff);
            statement.setInt(2, remaining + 1);
            ResultSet result = statement.executeQuery();
            while (result.next()) {
                if (ids.size() >= remaining) {
                    report.capped = true;
                    break;
                }
                ids.add(StorageIds.fromBytes(result.getBytes(1)));
            }
        } finally {
            statement.close();
        }
        return ids;
    }

    private void deleteByIds(Connection connection, String table, List<UUID> ids,
                             String phase, Progress progress) throws SQLException {
        PreparedStatement statement = JdbcSupport.prepare(connection,
            "DELETE FROM " + table + " WHERE id = ?");
        try {
            for (int index = 0; index < ids.size(); index++) {
                statement.setBytes(1, StorageIds.toBytes(ids.get(index)));
                statement.executeUpdate();
                reportProgress(progress, phase, index + 1, ids.size());
            }
        } finally {
            statement.close();
        }
    }

    private static void reportProgress(Progress progress, String phase, int completed, int total) {
        if (progress != null && (completed == total || completed % PROGRESS_STEP == 0)) {
            progress.update(phase, completed, total);
        }
    }

    private void pruneCrashReports(Report report, long cutoff, int cap) {
        List<CrashReport> reports = this.crashReporter.listReports();
        int removed = 0;
        for (int index = reports.size() - 1; index >= 0; index--) {
            CrashReport crash = reports.get(index);
            if (crash.getTimeMillis() <= 0 || crash.getTimeMillis() >= cutoff) {
                continue;
            }
            if (removed >= cap) {
                report.capped = true;
                break;
            }
            if (report.dryRun || this.crashReporter.delete(crash.getPath())) {
                removed++;
            } else {
                report.failedFiles++;
            }
        }
        report.crashReports += removed;
    }

    private void pruneBackups(Report report, long cutoff, int cap) {
        File[] entries = this.backupsDirectory.toFile().listFiles();
        if (entries == null) {
            return;
        }
        ArrayList<File> backups = new ArrayList<File>();
        for (int index = 0; index < entries.length; index++) {
            File entry = entries[index];
            if (entry.isDirectory() && entry.getName().startsWith(BACKUP_PREFIX)) {
                backups.add(entry);
            }
        }
        Collections.sort(backups, new BackupNameOrder());
        int newestValid = -1;
        for (int index = backups.size() - 1; index >= 0; index--) {
            if (isValidBackup(backups.get(index).toPath())) {
                newestValid = index;
                break;
            }
        }
        int removed = 0;
        for (int index = 0; index < backups.size(); index++) {
            if (index == newestValid) {
                continue;
            }
            File backup = backups.get(index);
            if (backup.lastModified() >= cutoff) {
                continue;
            }
            if (removed >= cap) {
                report.capped = true;
                break;
            }
            if (report.dryRun || deleteTree(backup)) {
                removed++;
            } else {
                report.failedFiles++;
            }
        }
        report.backups += removed;
    }

    private static boolean isValidBackup(Path backupDirectory) {
        return Files.isRegularFile(backupDirectory.resolve(MANIFEST_NAME))
            && Files.isRegularFile(backupDirectory.resolve(DATABASE_SQL));
    }

    private static boolean deleteTree(File file) {
        boolean deleted = true;
        if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int index = 0; index < children.length; index++) {
                    deleted = deleteTree(children[index]) && deleted;
                }
            }
        }
        return file.delete() && deleted;
    }

    private boolean checkpoint() {
        Connection connection = null;
        try {
            connection = this.database.connection();
            Statement statement = JdbcSupport.statement(connection);
            try {
                statement.execute("CHECKPOINT");
                return true;
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            return false;
        } finally {
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException ignored) {
                    // A failed close must not hide the completed prune.
                }
            }
        }
    }
}
