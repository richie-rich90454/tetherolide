package com.tetherolide.storage;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.logging.Logger;

/**
 * Converts a data directory between plaintext and AES-encrypted H2 storage.
 *
 * <p>Command line: {@code DatabaseEncryptionMigrator migrate|decrypt <data-dir>}
 * with the passphrase in {@code -Dtetherolide.database.passphrase} or
 * {@code TETHEROLIDE_DB_PASSPHRASE}. The desktop app stores the same key in the
 * OS vault instead.</p>
 *
 * <p>Safety order: a verified SQL backup, a raw rollback copy, import into a
 * staging database, schema and row-count checks, then a journaled swap where
 * the marker is written last. Any failure restores the rollback copy.</p>
 */
public final class DatabaseEncryptionMigrator {

    public static final String MIGRATE_COMMAND = "migrate";
    public static final String DECRYPT_COMMAND = "decrypt";
    public static final String PASSPHRASE_OPTION = "--passphrase";

    private static final Logger LOG = Logger.getLogger(DatabaseEncryptionMigrator.class.getName());
    private static final String USAGE =
            "Usage: DatabaseEncryptionMigrator migrate|decrypt <data-dir> [--passphrase <text>]";

    private final Path dataDirectory;
    private final DatabaseKey sourceKey;
    private final DatabaseKey targetKey;
    private final DatabaseKey backupKey;
    private Path backupPath;

    /**
     * @param sourceKey key that opens the current database, or null when plaintext
     * @param targetKey key for the converted database, or null when decrypting
     * @param backupKey key for the pre-migration backup; null reuses the database key
     */
    public DatabaseEncryptionMigrator(Path dataDirectory, DatabaseKey sourceKey,
            DatabaseKey targetKey, DatabaseKey backupKey) {
        if (dataDirectory == null) {
            throw new IllegalArgumentException("Data directory is required");
        }
        this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
        this.sourceKey = sourceKey;
        this.targetKey = targetKey;
        this.backupKey = backupKey;
    }

    public static void main(String[] args) {
        if (args.length < 2) {
            LOG.severe(USAGE);
            System.exit(2);
            return;
        }
        Path data = Paths.get(args[1]).toAbsolutePath().normalize();
        String passphrase = resolvePassphrase(args);
        try {
            String message;
            if (MIGRATE_COMMAND.equals(args[0])) {
                message = runMigrate(data, passphrase);
            } else if (DECRYPT_COMMAND.equals(args[0])) {
                message = runDecrypt(data, passphrase);
            } else {
                LOG.severe(USAGE);
                System.exit(2);
                return;
            }
            LOG.info(message);
        } catch (Exception error) {
            LOG.severe(error.getMessage() == null ? error.toString() : error.getMessage());
            System.exit(1);
        }
    }

    private static String runMigrate(Path data, String passphrase) throws Exception {
        if (DatabaseEncryption.exists(data)) {
            throw new IllegalStateException("The database is already encrypted: " + data);
        }
        if (passphrase == null) {
            throw new IllegalStateException("A target passphrase is required to enable encryption: "
                    + "-D" + DatabaseKey.PASSPHRASE_PROPERTY + " or " + DatabaseKey.PASSPHRASE_ENV);
        }
        DatabaseKey target = new DatabaseKey(passphrase.toCharArray(), DatabaseKey.SOURCE_PASSPHRASE);
        DatabaseKey backup = backupKeyFromEnvironment(target);
        try {
            return new DatabaseEncryptionMigrator(data, null, target, backup).run();
        } finally {
            target.close();
            if (backup != target) {
                backup.close();
            }
        }
    }

    private static String runDecrypt(Path data, String passphrase) throws Exception {
        if (!DatabaseEncryption.exists(data)) {
            throw new IllegalStateException("The database is not encrypted: " + data);
        }
        if (passphrase == null) {
            throw new IllegalStateException("The database passphrase is required to decrypt: "
                    + "-D" + DatabaseKey.PASSPHRASE_PROPERTY + " or " + DatabaseKey.PASSPHRASE_ENV);
        }
        DatabaseKey source = new DatabaseKey(passphrase.toCharArray(), DatabaseKey.SOURCE_PASSPHRASE);
        DatabaseKey backup = backupKeyFromEnvironment(source);
        try {
            return new DatabaseEncryptionMigrator(data, source, null, backup).run();
        } finally {
            source.close();
            if (backup != source) {
                backup.close();
            }
        }
    }

    private static DatabaseKey backupKeyFromEnvironment(DatabaseKey fallback) {
        String value = System.getProperty(DatabaseKey.BACKUP_PASSPHRASE_PROPERTY);
        if (value == null) {
            value = System.getenv(DatabaseKey.BACKUP_PASSPHRASE_ENV);
        }
        if (value == null || value.length() == 0) {
            return fallback;
        }
        return new DatabaseKey(value.toCharArray(), DatabaseKey.SOURCE_PASSPHRASE);
    }

    private static String resolvePassphrase(String[] args) {
        for (int index = 2; index + 1 < args.length; index++) {
            if (PASSPHRASE_OPTION.equals(args[index])) {
                return args[index + 1];
            }
        }
        String value = System.getProperty(DatabaseKey.PASSPHRASE_PROPERTY);
        if (value == null || value.length() == 0) {
            value = System.getenv(DatabaseKey.PASSPHRASE_ENV);
        }
        return value == null || value.length() == 0 ? null : value;
    }

    /** Runs the conversion and returns a short, key-free result message. */
    public String run() throws Exception {
        // Recover a swap interrupted by an earlier crash before touching anything.
        DatabaseMigrationState.recover(this.dataDirectory);
        boolean encrypting = this.targetKey != null;
        if (encrypting && DatabaseEncryption.exists(this.dataDirectory)) {
            throw new IllegalStateException("The database is already encrypted");
        }
        if (!encrypting && !DatabaseEncryption.exists(this.dataDirectory)) {
            throw new IllegalStateException("The database is not encrypted");
        }
        SchemaCounts counts = createPreMigrationBackup();
        Path backup = this.backupPath;
        DatabaseMigrationState.captureRollback(this.dataDirectory);
        importIntoTarget(counts, backup);
        swap(encrypting);
        DatabaseMigrationState.deleteTree(DatabaseMigrationState.stagingDirectory(
                this.dataDirectory).toFile());
        DatabaseMigrationState.deleteTree(DatabaseMigrationState.rollbackDirectory(
                this.dataDirectory).toFile());
        return encrypting
                ? "Database encrypted with AES; keyId " + this.targetKey.keyId()
                : "Database decrypted to plaintext";
    }

    /** Opens the source, backs it up, verifies the backup, and returns schema counts. */
    private SchemaCounts createPreMigrationBackup() throws SQLException {
        Database source = openSource();
        try {
            source.migrate();
            SchemaCounts counts = readCounts(source);
            Path backupDirectory = DatabaseMigrationState.backupDirectory(this.dataDirectory);
            DatabaseMigrationState.deleteTree(backupDirectory.toFile());
            BackupService backups = new BackupService(source,
                    this.dataDirectory.resolve("attachments"), this.backupKey);
            this.backupPath = backups.backup(backupDirectory);
            backups.verify(this.backupPath);
            return counts;
        } finally {
            source.close();
        }
    }

    private Database openSource() {
        DatabaseKey duplicate = this.sourceKey == null ? null : this.sourceKey.duplicate();
        Database source = new Database(this.dataDirectory, duplicate);
        try {
            source.connection().close();
            return source;
        } catch (SQLException inUse) {
            source.close();
            throw new IllegalStateException("Refusing to migrate: the database is in use or cannot "
                    + "be opened. Close Tetherolide first. (" + firstLine(inUse.getMessage()) + ")",
                    inUse);
        }
    }

    private void importIntoTarget(SchemaCounts expected, Path backup) throws SQLException {
        Path staging = DatabaseMigrationState.stagingDirectory(this.dataDirectory);
        DatabaseMigrationState.deleteTree(staging.toFile());
        DatabaseKey duplicate = this.targetKey == null ? null : this.targetKey.duplicate();
        Database staged = new Database(staging, duplicate);
        try {
            String sql = BackupService.readBackupSql(backup, this.backupKey);
            BackupService.importSqlText(sql, staged);
            verifyCounts(staged, expected);
        } finally {
            staged.close();
        }
    }

    private void swap(boolean encrypting) {
        String keyId = this.targetKey == null ? "" : this.targetKey.keyId();
        DatabaseMigrationState.write(this.dataDirectory, keyId, encrypting);
        try {
            DatabaseMigrationState.moveLiveToRollback(this.dataDirectory);
            DatabaseMigrationState.moveStagingIntoPlace(this.dataDirectory);
            if (encrypting) {
                DatabaseEncryption.write(this.dataDirectory,
                        this.targetKey.reference(), this.targetKey.keyId());
            } else {
                DatabaseEncryption.delete(this.dataDirectory);
            }
        } catch (RuntimeException swapFailure) {
            DatabaseMigrationState.restoreRollback(this.dataDirectory);
            DatabaseMigrationState.clear(this.dataDirectory);
            throw new IllegalStateException("Migration failed while swapping files; the original "
                    + "database was restored: " + swapFailure.getMessage(), swapFailure);
        }
        DatabaseMigrationState.clear(this.dataDirectory);
    }

    private static SchemaCounts readCounts(Database database) throws SQLException {
        Connection connection = database.connection();
        try {
            SchemaCounts counts = new SchemaCounts(readSchemaVersion(connection));
            Statement statement = JdbcSupport.statement(connection);
            try {
                ResultSet tables = statement.executeQuery("SELECT TABLE_NAME FROM "
                        + "INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'PUBLIC' "
                        + "AND TABLE_TYPE = 'BASE TABLE' ORDER BY TABLE_NAME");
                while (tables.next()) {
                    counts.put(tables.getString(1), readRowCount(connection, tables.getString(1)));
                }
            } finally {
                statement.close();
            }
            return counts;
        } finally {
            connection.close();
        }
    }

    private static long readRowCount(Connection connection, String table) throws SQLException {
        String quoted = '"' + table.replace("\"", "\"\"") + '"';
        PreparedStatement statement = JdbcSupport.prepare(connection,
                "SELECT COUNT(*) FROM " + quoted);
        try {
            ResultSet result = statement.executeQuery();
            return result.next() ? result.getLong(1) : 0L;
        } finally {
            statement.close();
        }
    }

    private static int readSchemaVersion(Connection connection) {
        Statement statement = null;
        try {
            statement = connection.createStatement();
            ResultSet result = statement.executeQuery("SELECT MAX(version) FROM schema_version");
            return result.next() ? result.getInt(1) : 0;
        } catch (SQLException missingTable) {
            return 0;
        } finally {
            if (statement != null) {
                try {
                    statement.close();
                } catch (SQLException ignored) {
                    // The schema version is diagnostic only.
                }
            }
        }
    }

    private static void verifyCounts(Database staged, SchemaCounts expected) throws SQLException {
        SchemaCounts actual = readCounts(staged);
        if (actual.version() != expected.version()) {
            throw new IllegalStateException("Schema version mismatch after import: expected "
                    + expected.version() + ", got " + actual.version());
        }
        List<String> names = expected.tableNames();
        for (int index = 0; index < names.size(); index++) {
            String table = names.get(index);
            long wanted = expected.rowCount(table);
            long found = actual.rowCount(table);
            if (wanted != found) {
                throw new IllegalStateException("Row count mismatch for " + table
                        + ": expected " + wanted + ", got " + found);
            }
        }
        if (actual.tableCount() != expected.tableCount()) {
            throw new IllegalStateException("Table count mismatch after import: expected "
                    + expected.tableCount() + ", got " + actual.tableCount());
        }
    }

    private static String firstLine(String message) {
        if (message == null) {
            return "unknown error";
        }
        int newline = message.indexOf('\n');
        return newline < 0 ? message : message.substring(0, newline);
    }

    /** Schema version plus row counts for every application table. */
    private static final class SchemaCounts {

        private final int version;
        private final HashMap<String, Long> rows = new HashMap<String, Long>();

        SchemaCounts(int versionValue) {
            this.version = versionValue;
        }

        void put(String table, long count) {
            this.rows.put(table, Long.valueOf(count));
        }

        int version() {
            return this.version;
        }

        int tableCount() {
            return this.rows.size();
        }

        long rowCount(String table) {
            Long value = this.rows.get(table);
            return value == null ? -1L : value.longValue();
        }

        List<String> tableNames() {
            return new java.util.ArrayList<String>(this.rows.keySet());
        }
    }
}
