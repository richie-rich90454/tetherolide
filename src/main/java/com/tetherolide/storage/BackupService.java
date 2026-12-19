package com.tetherolide.storage;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/** Creates consistent online H2 backups with hashed attachment manifests. */
public final class BackupService {

    private static final int DEFAULT_KEEP_COUNT = 5;
    private static final String ATTACHMENT_PREFIX = "attachments/";
    private static final String STAGING_PREFIX = ".tetherolide-restore-";
    private static final String MANIFEST_NAME = "manifest.txt";
    private static final String DATABASE_SQL = "database.sql";
    private static final String SCHEMA_VERSION_FILE = "schema-version.txt";
    private static final String QUARANTINE_PREFIX = ".partial-";
    private static final String MIGRATION_MANIFEST = "database/migrations/migrations.txt";
    // Why: a backup is untrusted input; these H2 constructs can run Java or reach
    // the file system even when the statement starts with an allowed keyword.
    private static final String[] FORBIDDEN_TOKENS = {
        "ALIAS", "LINKED", "RUNSCRIPT", "TRIGGER", "CSVREAD", "CSVWRITE",
        "FILE_READ", "FILE_WRITE", "LINK_SCHEMA", "JAVA_OBJECT"
    };

    private final Database database;
    private final Path attachmentsRoot;
    private final AttachmentStore attachmentStore;
    private final int keepCount;
    private final DatabaseKey backupKey;

    public BackupService(Database database) {
        this(database, database.dataDirectory().resolve("attachments"), DEFAULT_KEEP_COUNT, null);
    }

    public BackupService(Database database, Path attachmentsRoot) {
        this(database, attachmentsRoot, DEFAULT_KEEP_COUNT, null);
    }

    public BackupService(Database database, Path attachmentsRoot, int keepCount) {
        this(database, attachmentsRoot, keepCount, null);
    }

    public BackupService(Database database, Path attachmentsRoot, DatabaseKey backupKey) {
        this(database, attachmentsRoot, DEFAULT_KEEP_COUNT, backupKey);
    }

    public BackupService(Database database, Path attachmentsRoot, int keepCount,
            DatabaseKey backupKey) {
        this.database = database;
        this.attachmentsRoot = attachmentsRoot.toAbsolutePath().normalize();
        this.attachmentStore = new AttachmentStore(this.attachmentsRoot, database);
        this.keepCount = keepCount < 1 ? 1 : keepCount;
        this.backupKey = backupKey;
    }

    /** Writes one backup directory and returns its path. */
    public Path backup(Path destinationDirectory) {
        KeyLease lease = leaseBackupKey();
        try {
            Files.createDirectories(destinationDirectory);
            String name = "backup-" + System.currentTimeMillis();
            Path backupDirectory = destinationDirectory.resolve(name);
            int suffix = 1;
            while (Files.exists(backupDirectory)) {
                backupDirectory = destinationDirectory.resolve(name + "-" + suffix);
                suffix++;
            }
            Files.createDirectories(backupDirectory);

            Path sqlFile = backupDirectory.resolve(DATABASE_SQL);
            this.writeDatabaseBackup(sqlFile, lease.key());
            this.writeManifest(backupDirectory, sqlFile, lease.key());
            this.rotate(destinationDirectory);
            return backupDirectory;
        } catch (SQLException error) {
            throw new IllegalStateException("Database backup failed: " + error.getMessage(), error);
        } catch (Exception error) {
            throw new IllegalStateException("Backup failed: " + error.getMessage(), error);
        } finally {
            lease.close();
        }
    }

    /**
     * A separate backup key when configured; otherwise, for an encrypted
     * database, the database key itself so a backup is never plaintext.
     * Null means a plaintext database with no backup key.
     */
    private KeyLease leaseBackupKey() {
        if (this.backupKey != null) {
            return new KeyLease(this.backupKey, false);
        }
        if (this.database.isEncrypted()) {
            return new KeyLease(this.database.duplicateKey(), true);
        }
        return new KeyLease(null, false);
    }

    /** Owns a derived key only when it was duplicated for this operation. */
    private static final class KeyLease implements AutoCloseable {

        private final DatabaseKey key;
        private final boolean owned;

        KeyLease(DatabaseKey keyValue, boolean ownedValue) {
            this.key = keyValue;
            this.owned = ownedValue;
        }

        DatabaseKey key() {
            return this.key;
        }

        public void close() {
            if (this.owned && this.key != null) {
                this.key.close();
            }
        }
    }

    /** Verifies that every file listed in the manifest still has its recorded hash. */
    public void verify(Path backupDirectory) {
        Path root = backupDirectory.toAbsolutePath().normalize();
        this.requireSupportedSchema(this.manifestSchemaVersion(root), "Backup");
        this.verifyCipherMetadata(root);
        List<String> lines = readManifest(root);
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            if (isMetadataLine(line)) {
                continue;
            }
            int split = line.indexOf("  ");
            if (split < 0) {
                throw new IllegalStateException("Malformed backup manifest entry: " + line);
            }
            String expected = line.substring(0, split);
            String relative = line.substring(split + 2);
            Path file = this.resolveEntry(root, relative);
            if (!Files.exists(file)) {
                throw new IllegalStateException("Backup file is missing: " + relative);
            }
            String actual;
            try {
                actual = HexFormat.of().formatHex(this.attachmentStore.hash(file));
            } catch (Exception error) {
                throw new IllegalStateException("Could not hash backup file: " + relative, error);
            }
            if (!expected.equals(actual)) {
                throw new IllegalStateException("Backup hash mismatch for " + relative);
            }
        }
    }

    /** Fails when the manifest says AES-GCM but the available key has another identifier. */
    private void verifyCipherMetadata(Path backupDirectory) {
        String cipher = manifestValue(backupDirectory, "cipher");
        if (cipher.length() == 0 || "none".equalsIgnoreCase(cipher)) {
            return;
        }
        KeyLease lease = leaseBackupKey();
        try {
            if (lease.key() == null) {
                throw new IllegalStateException("Backup is encrypted but no backup key is available");
            }
            String recorded = manifestValue(backupDirectory, "keyId");
            if (!recorded.equals(lease.key().keyId())) {
                throw new IllegalStateException("The backup key does not match this backup "
                        + "(expected keyId " + recorded + ")");
            }
        } finally {
            lease.close();
        }
    }

    private static boolean isMetadataLine(String line) {
        String trimmed = line.trim();
        return trimmed.length() == 0 || trimmed.startsWith("#")
                || trimmed.startsWith("cipher:") || trimmed.startsWith("keyId:");
    }

    private static String manifestValue(Path backupDirectory, String name) {
        List<String> lines = readManifest(backupDirectory);
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index).trim();
            if (line.startsWith(name + ":")) {
                return line.substring(name.length() + 1).trim();
            }
        }
        return "";
    }

    /**
     * Restores a verified backup into a fresh directory that is separate from the live
     * database directory. Nothing is written to the target until every check passes.
     */
    public void restore(Path backupDirectory, Path targetDataDirectory) {
        // Verification must happen before any target file is touched.
        Path root = backupDirectory.toAbsolutePath().normalize();
        this.verify(root);

        Path live;
        Path target;
        try {
            live = this.database.dataDirectory().toRealPath();
            Path absolute = targetDataDirectory.toAbsolutePath().normalize();
            target = Files.exists(absolute) ? absolute.toRealPath() : absolute;
        } catch (IOException error) {
            throw new IllegalStateException("Could not resolve restore paths: " + error.getMessage(), error);
        }
        if (live.equals(target)) {
            throw new IllegalStateException(
                    "Restore target must be separate from the live database directory: " + target);
        }
        if (target.getParent() == null) {
            throw new IllegalStateException("Restore target has no parent directory: " + target);
        }
        if (Files.exists(target) && !this.isEmptyDirectory(target)) {
            throw new IllegalStateException("Restore target is not empty: " + target);
        }

        KeyLease lease = leaseBackupKey();
        Path staging = null;
        try {
            Files.createDirectories(target.getParent());
            staging = Files.createTempDirectory(target.getParent(), STAGING_PREFIX);
            // The restored database keeps the live encryption key so it can be reopened.
            Database restored = new Database(staging, this.database.duplicateKey());
            try {
                this.importDatabaseScript(root, restored, lease.key());
                this.verifyImported(restored);
                this.migrateRestored(restored, staging);
            } finally {
                restored.close();
            }
            this.copyEncryptionMarker(staging);
            this.restoreAttachments(root, staging);
            this.swap(staging, target);
            staging = null;
        } catch (Exception error) {
            if (error instanceof IllegalStateException) {
                throw (IllegalStateException) error;
            }
            throw new IllegalStateException("Restore failed: " + error.getMessage(), error);
        } finally {
            lease.close();
            if (staging != null) {
                this.deleteTree(staging.toFile());
            }
        }
    }

    /** Keeps the restored directory encrypted exactly like the live one. */
    private void copyEncryptionMarker(Path staging) {
        if (!this.database.isEncrypted()) {
            return;
        }
        Path marker = this.database.dataDirectory().resolve(DatabaseEncryption.FILE_NAME);
        if (!Files.isRegularFile(marker)) {
            throw new IllegalStateException("The live encryption marker is missing: " + marker);
        }
        try {
            Files.copy(marker, staging.resolve(DatabaseEncryption.FILE_NAME),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            throw new IllegalStateException("Could not copy the encryption marker: "
                    + error.getMessage(), error);
        }
    }

    /** Reads database.sql, decrypting it first when the manifest records AES-GCM. */
    private void importDatabaseScript(Path backupDirectory, Database restored, DatabaseKey key) {
        importSqlText(readBackupSql(backupDirectory, key), restored);
    }

    /** Reads database.sql, decrypting it first when the manifest records AES-GCM. */
    static String readBackupSql(Path backupDirectory, DatabaseKey key) {
        Path sqlFile = backupDirectory.resolve(DATABASE_SQL);
        String cipher = manifestValue(backupDirectory, "cipher");
        if (cipher.length() == 0 || "none".equalsIgnoreCase(cipher)) {
            try {
                return new String(Files.readAllBytes(sqlFile), StandardCharsets.UTF_8);
            } catch (IOException error) {
                throw new IllegalStateException("Could not read the backed-up SQL: "
                        + error.getMessage(), error);
            }
        }
        if (key == null) {
            throw new IllegalStateException("Backup is encrypted but no backup key is available");
        }
        byte[] decrypted;
        try {
            decrypted = BackupCipher.decrypt(Files.readAllBytes(sqlFile), key);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read the encrypted backup: "
                    + error.getMessage(), error);
        }
        try {
            return new String(decrypted, StandardCharsets.UTF_8);
        } finally {
            java.util.Arrays.fill(decrypted, (byte) 0);
        }
    }

    /** Brings an older restored database up to the current schema; refuses a newer one. */
    private void migrateRestored(Database restored, Path staging) {
        int restoredVersion = this.readSchemaVersion(restored);
        this.requireSupportedSchema(restoredVersion, "Restored backup");
        int supported = this.supportedSchemaVersion();
        if (restoredVersion >= supported) {
            return;
        }
        new MigrationRunner().migrate(restored);
        // MigrationRunner takes a safety backup before applying; it is a temp copy only.
        this.deleteTree(staging.resolve("backups").toFile());
        this.verifyImported(restored);
    }

    private void writeDatabaseBackup(Path sqlFile, DatabaseKey key) throws SQLException {
        Connection connection = this.database.connection();
        try {
            Statement statement = JdbcSupport.statement(connection);
            try {
                String path = sqlFile.toAbsolutePath().toString().replace('\\', '/').replace("'", "''");
                // SCRIPT emits portable SQL; BACKUP emits a zip of live database files.
                statement.execute("SCRIPT TO '" + path + "'");
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
        if (key != null) {
            encryptSqlFile(sqlFile, key);
        }
    }

    /** Encrypts the SQL export in place; removes it rather than leave plaintext behind. */
    private static void encryptSqlFile(Path sqlFile, DatabaseKey key) {
        byte[] plaintext = null;
        try {
            plaintext = Files.readAllBytes(sqlFile);
            Files.write(sqlFile, BackupCipher.encrypt(plaintext, key));
        } catch (Exception error) {
            try {
                Files.deleteIfExists(sqlFile);
            } catch (IOException ignored) {
                // The backup directory is discarded on failure by the caller.
            }
            throw new IllegalStateException("Backup encryption failed and the plaintext "
                    + "export was removed: " + error.getMessage(), error);
        } finally {
            if (plaintext != null) {
                java.util.Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    /** Shared allow-listed importer used by restore and by the encryption migrator. */
    static void importSql(Path sqlFile, Database restored) {
        if (!Files.exists(sqlFile)) {
            throw new IllegalStateException("Backup SQL file is missing: " + sqlFile);
        }
        String sql;
        try {
            sql = new String(Files.readAllBytes(sqlFile), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read the backed-up SQL: " + error.getMessage(), error);
        }
        importSqlText(sql, restored);
    }

    /** Shared allow-listed importer used by restore and by the encryption migrator. */
    static void importSqlText(String sql, Database restored) {
        // Why: H2 RUNSCRIPT executes every statement, including CREATE ALIAS, which
        // can run arbitrary Java. Only the statements this app's SCRIPT emits run.
        List<String> statements = splitStatements(sql);
        Connection connection = null;
        try {
            connection = restored.connection();
            Statement statement = JdbcSupport.statement(connection);
            try {
                for (int index = 0; index < statements.size(); index++) {
                    String next = statements.get(index);
                    if (isIgnoredStatement(next)) {
                        // The restore connection already creates the app user; a
                        // backup must not add or change database accounts.
                        continue;
                    }
                    validateStatement(next);
                    statement.execute(next);
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not import the backed-up SQL: " + error.getMessage(), error);
        } finally {
            closeQuietly(connection);
        }
    }

    private static boolean isIgnoredStatement(String statement) {
        return startsWithIgnoreCase(statement.trim(), "CREATE USER ");
    }

    private static void validateStatement(String statement) {
        String trimmed = statement.trim();
        if (!isAllowedStatement(trimmed)) {
            throw new IllegalStateException(
                    "Backup contains a statement that is not safe to restore: " + summarize(trimmed));
        }
        String withoutLiterals = stripLiterals(trimmed).toUpperCase(Locale.ROOT);
        for (int index = 0; index < FORBIDDEN_TOKENS.length; index++) {
            if (containsWord(withoutLiterals, FORBIDDEN_TOKENS[index])) {
                throw new IllegalStateException(
                        "Backup contains a forbidden operation: " + FORBIDDEN_TOKENS[index]);
            }
        }
    }

    private static boolean isAllowedStatement(String statement) {
        if (startsWithIgnoreCase(statement, "CREATE TABLE ")
                || startsWithIgnoreCase(statement, "CREATE CACHED TABLE ")
                || startsWithIgnoreCase(statement, "CREATE MEMORY TABLE ")
                || startsWithIgnoreCase(statement, "CREATE INDEX ")
                || startsWithIgnoreCase(statement, "INSERT INTO ")
                || startsWithIgnoreCase(statement, "SET WRITE_DELAY ")) {
            return true;
        }
        if (startsWithIgnoreCase(statement, "CREATE UNIQUE")
                && containsIgnoreCase(statement, " INDEX ")) {
            return true;
        }
        if (startsWithIgnoreCase(statement, "ALTER TABLE ")) {
            return containsIgnoreCase(statement, " ADD CONSTRAINT ");
        }
        return false;
    }

    private static List<String> splitStatements(String sql) {
        ArrayList<String> statements = new ArrayList<String>();
        StringBuilder current = new StringBuilder();
        int index = 0;
        while (index < sql.length()) {
            char character = sql.charAt(index);
            if (isQuote(character)) {
                int stop = skipQuoted(sql, index);
                current.append(sql, index, stop);
                index = stop;
            } else if (isLineComment(sql, index)) {
                index = skipLineComment(sql, index);
            } else if (isBlockComment(sql, index)) {
                index = skipBlockComment(sql, index);
            } else if (character == ';') {
                addStatement(statements, current);
                index++;
            } else {
                current.append(character);
                index++;
            }
        }
        addStatement(statements, current);
        return statements;
    }

    private static boolean isQuote(char character) {
        return character == '\'' || character == '"';
    }

    private static int skipQuoted(String sql, int index) {
        char quote = sql.charAt(index);
        int end = index + 1;
        while (end < sql.length()) {
            char next = sql.charAt(end);
            if (next == quote) {
                if (end + 1 < sql.length() && sql.charAt(end + 1) == quote) {
                    end += 2;
                    continue;
                }
                break;
            }
            end++;
        }
        return end + 1 > sql.length() ? sql.length() : end + 1;
    }

    private static boolean isLineComment(String sql, int index) {
        return sql.charAt(index) == '-' && index + 1 < sql.length()
                && sql.charAt(index + 1) == '-';
    }

    private static int skipLineComment(String sql, int index) {
        int end = sql.indexOf('\n', index);
        return end < 0 ? sql.length() : end;
    }

    private static boolean isBlockComment(String sql, int index) {
        return sql.charAt(index) == '/' && index + 1 < sql.length()
                && sql.charAt(index + 1) == '*';
    }

    private static int skipBlockComment(String sql, int index) {
        int end = sql.indexOf("*/", index + 2);
        return end < 0 ? sql.length() : end + 2;
    }

    private static void addStatement(List<String> statements, StringBuilder current) {
        String statement = current.toString().trim();
        if (statement.length() > 0) {
            statements.add(statement);
        }
        current.setLength(0);
    }

    /** Blanks out string literals and quoted identifiers so keywords inside data are ignored. */
    private static String stripLiterals(String sql) {
        StringBuilder output = new StringBuilder();
        int index = 0;
        while (index < sql.length()) {
            char character = sql.charAt(index);
            if (isQuote(character)) {
                index = skipQuoted(sql, index);
                output.append(' ');
            } else {
                output.append(character);
                index++;
            }
        }
        return output.toString();
    }

    private static boolean containsWord(String text, String word) {
        int index = 0;
        while (index < text.length()) {
            int found = text.indexOf(word, index);
            if (found < 0) {
                return false;
            }
            int after = found + word.length();
            boolean beforeBoundary = found == 0
                    || (!Character.isLetterOrDigit(text.charAt(found - 1))
                        && text.charAt(found - 1) != '_');
            boolean afterBoundary = after >= text.length()
                    || (!Character.isLetterOrDigit(text.charAt(after))
                        && text.charAt(after) != '_');
            if (beforeBoundary && afterBoundary) {
                return true;
            }
            index = after;
        }
        return false;
    }

    private static boolean startsWithIgnoreCase(String text, String prefix) {
        return text.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private static boolean containsIgnoreCase(String text, String part) {
        return text.toUpperCase(Locale.ROOT).contains(part.toUpperCase(Locale.ROOT));
    }

    private static String summarize(String statement) {
        int newline = statement.indexOf('\n');
        String first = newline < 0 ? statement : statement.substring(0, newline);
        first = first.trim();
        if (first.length() > 60) {
            first = first.substring(0, 60) + "...";
        }
        return first;
    }

    private void verifyImported(Database restored) {
        String[] required = {"SCHEMA_VERSION", "CONVERSATIONS", "MESSAGES", "ATTACHMENTS"};
        Connection connection = null;
        try {
            connection = restored.connection();
            HashSet<String> found = new HashSet<String>();
            PreparedStatement tables = JdbcSupport.prepare(connection,
                    "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES "
                    + "WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_TYPE = 'BASE TABLE'");
            try {
                ResultSet result = tables.executeQuery();
                while (result.next()) {
                    found.add(result.getString(1));
                }
            } finally {
                tables.close();
            }
            for (int index = 0; index < required.length; index++) {
                if (!found.contains(required[index])) {
                    throw new IllegalStateException("Restored database is missing table: " + required[index]);
                }
            }

            // Why: a valid backup has no executable objects; anything else came from tampering.
            requireEmpty(connection, "SELECT COUNT(*) FROM INFORMATION_SCHEMA.ROUTINES "
                    + "WHERE ROUTINE_SCHEMA <> 'INFORMATION_SCHEMA'", "routine or alias");
            requireEmpty(connection, "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TRIGGERS "
                    + "WHERE TRIGGER_SCHEMA <> 'INFORMATION_SCHEMA'", "trigger");
            requireEmpty(connection, "SELECT COUNT(*) FROM INFORMATION_SCHEMA.VIEWS "
                    + "WHERE TABLE_SCHEMA <> 'INFORMATION_SCHEMA'", "view");

            PreparedStatement history = JdbcSupport.prepare(connection,
                    "SELECT version, checksum FROM schema_version ORDER BY version");
            int expected = 1;
            try {
                ResultSet result = history.executeQuery();
                while (result.next()) {
                    int version = result.getInt(1);
                    String checksum = result.getString(2);
                    if (version != expected || checksum == null || checksum.length() == 0) {
                        throw new IllegalStateException(
                                "Restored migration history is invalid at version " + version);
                    }
                    expected++;
                }
            } finally {
                history.close();
            }
            if (expected == 1) {
                throw new IllegalStateException("Restored database has no migration history");
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not verify the restored database: " + error.getMessage(), error);
        } finally {
            closeQuietly(connection);
        }
    }

    private static void requireEmpty(Connection connection, String query, String label)
            throws SQLException {
        PreparedStatement statement = JdbcSupport.prepare(connection, query);
        try {
            ResultSet result = statement.executeQuery();
            if (result.next() && result.getInt(1) > 0) {
                throw new IllegalStateException(
                        "Restored database contains an unexpected " + label);
            }
        } finally {
            statement.close();
        }
    }

    private void restoreAttachments(Path backupDirectory, Path staging) {
        Path targetRoot = staging.resolve("attachments");
        List<String> lines = readManifest(backupDirectory);
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            if (isMetadataLine(line)) {
                continue;
            }
            int split = line.indexOf("  ");
            if (split < 0) {
                throw new IllegalStateException("Malformed backup manifest entry: " + line);
            }
            String expected = line.substring(0, split);
            String relative = line.substring(split + 2);
            if (!relative.startsWith(ATTACHMENT_PREFIX)) {
                continue;
            }
            Path source = this.resolveAttachment(relative);
            Path destination = targetRoot.resolve(relative.substring(ATTACHMENT_PREFIX.length())).normalize();
            if (!destination.startsWith(targetRoot)) {
                throw new IllegalStateException("Attachment path escapes the restore directory: " + relative);
            }
            try {
                Files.createDirectories(destination.getParent());
                Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING);
                String actual = HexFormat.of().formatHex(this.attachmentStore.hash(destination));
                if (!expected.equals(actual)) {
                    throw new IllegalStateException("Restored attachment hash mismatch for " + relative);
                }
            } catch (IOException error) {
                throw new IllegalStateException(
                        "Could not restore attachment " + relative + ": " + error.getMessage(), error);
            }
        }
    }

    private void swap(Path staging, Path target) {
        try {
            if (Files.exists(target)) {
                Files.delete(target);
            }
            try {
                Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException error) {
                // Some file systems cannot atomically rename a freshly created directory.
                Files.move(staging, target);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Could not place the restored database: " + error.getMessage(), error);
        }
    }

    private boolean isEmptyDirectory(Path path) {
        File[] entries = path.toFile().listFiles();
        return entries != null && entries.length == 0;
    }

    private static List<String> readManifest(Path backupDirectory) {
        Path manifest = backupDirectory.resolve(MANIFEST_NAME);
        try {
            return Files.readAllLines(manifest, StandardCharsets.UTF_8);
        } catch (Exception error) {
            throw new IllegalStateException("Could not read backup manifest: " + manifest, error);
        }
    }

    /** Returns the schema version recorded beside the manifest, or -1 for an older backup. */
    private int manifestSchemaVersion(Path backupDirectory) {
        Path versionFile = backupDirectory.resolve(SCHEMA_VERSION_FILE);
        if (!Files.exists(versionFile)) {
            return -1;
        }
        try {
            String text = new String(Files.readAllBytes(versionFile), StandardCharsets.UTF_8).trim();
            return Integer.parseInt(text);
        } catch (Exception error) {
            throw new IllegalStateException("Backup has an invalid schema version file: " + versionFile, error);
        }
    }

    private int currentSchemaVersion() {
        return this.readSchemaVersion(this.database);
    }

    private int readSchemaVersion(Database target) {
        Connection connection = null;
        try {
            connection = target.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT MAX(version) FROM schema_version");
            try {
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    return result.getInt(1);
                }
                return 0;
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            return 0;
        } finally {
            closeQuietly(connection);
        }
    }

    /** Highest migration version shipped with this application. */
    private int supportedSchemaVersion() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = BackupService.class.getClassLoader();
        }
        InputStream stream = loader.getResourceAsStream(MIGRATION_MANIFEST);
        if (stream == null) {
            return Integer.MAX_VALUE;
        }
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        int count = 0;
        try {
            String line = reader.readLine();
            while (line != null) {
                String trimmed = line.trim();
                if (trimmed.length() > 0 && !trimmed.startsWith("#")) {
                    count++;
                }
                line = reader.readLine();
            }
        } catch (IOException error) {
            return Integer.MAX_VALUE;
        } finally {
            try {
                reader.close();
            } catch (IOException ignored) {
                // The manifest stream is classpath-only and needs no recovery.
            }
        }
        return count;
    }

    private void requireSupportedSchema(int version, String source) {
        if (version < 0) {
            return;
        }
        int supported = this.supportedSchemaVersion();
        if (version > supported) {
            throw new IllegalStateException(source + " schema version " + version
                    + " is newer than this application supports (" + supported
                    + "). Update Tetherolide before restoring.");
        }
    }

    private boolean isValidBackup(Path backupDirectory) {
        return Files.isRegularFile(backupDirectory.resolve(MANIFEST_NAME))
                && Files.isRegularFile(backupDirectory.resolve(DATABASE_SQL));
    }

    /**
     * Quarantines backup directories left incomplete by a crash so rotation and restore
     * never treat them as usable. Returns the number of directories moved aside.
     */
    public int recover(Path destinationDirectory) {
        if (!Files.isDirectory(destinationDirectory)) {
            return 0;
        }
        File[] entries = destinationDirectory.toFile().listFiles();
        if (entries == null) {
            return 0;
        }
        int quarantined = 0;
        for (int index = 0; index < entries.length; index++) {
            File entry = entries[index];
            if (!entry.isDirectory() || !entry.getName().startsWith("backup-")) {
                continue;
            }
            if (this.isValidBackup(entry.toPath())) {
                continue;
            }
            Path source = entry.toPath();
            Path target = source.resolveSibling(QUARANTINE_PREFIX + entry.getName());
            int suffix = 1;
            while (Files.exists(target)) {
                target = source.resolveSibling(QUARANTINE_PREFIX + entry.getName() + "-" + suffix);
                suffix++;
            }
            try {
                Files.move(source, target);
                quarantined++;
            } catch (IOException error) {
                // Why: a locked partial folder is retried on the next startup, not deleted.
            }
        }
        return quarantined;
    }

    private Path resolveEntry(Path backupDirectory, String relative) {
        if (relative.startsWith(ATTACHMENT_PREFIX)) {
            return this.resolveAttachment(relative);
        }
        Path file = backupDirectory.resolve(relative).normalize();
        if (!file.startsWith(backupDirectory)) {
            throw new IllegalStateException("Backup entry path escapes its directory: " + relative);
        }
        return realWithin(backupDirectory, file, relative);
    }

    private Path resolveAttachment(String relative) {
        String key = relative.substring(ATTACHMENT_PREFIX.length());
        Path source = this.attachmentsRoot.resolve(key).normalize();
        if (!source.startsWith(this.attachmentsRoot)) {
            throw new IllegalStateException("Attachment path escapes its root: " + relative);
        }
        return realWithin(this.attachmentsRoot, source, relative);
    }

    private static Path realWithin(Path root, Path candidate, String relative) {
        if (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
            try {
                if (!candidate.toRealPath().startsWith(root.toRealPath())) {
                    throw new IllegalStateException("Backup entry path escapes its root: " + relative);
                }
            } catch (IOException error) {
                throw new IllegalStateException("Backup entry cannot be resolved: " + relative, error);
            }
        }
        return candidate;
    }

    private void writeManifest(Path backupDirectory, Path sqlFile, DatabaseKey encryptionKey) throws Exception {
        StringBuilder contents = new StringBuilder();
        contents.append("cipher: ");
        contents.append(encryptionKey == null ? "none" : BackupCipher.CIPHER_NAME);
        contents.append('\n');
        if (encryptionKey != null) {
            contents.append("keyId: ");
            contents.append(encryptionKey.keyId());
            contents.append('\n');
        }
        this.appendEntry(contents, DATABASE_SQL, sqlFile);
        ArrayList<File> files = new ArrayList<File>();
        this.collectFiles(this.attachmentsRoot.toFile(), files);
        for (int index = 0; index < files.size(); index++) {
            File file = files.get(index);
            String key = this.attachmentsRoot.relativize(file.toPath()).toString().replace('\\', '/');
            this.appendEntry(contents, ATTACHMENT_PREFIX + key, file.toPath());
        }
        Files.write(backupDirectory.resolve(MANIFEST_NAME),
                contents.toString().getBytes(StandardCharsets.UTF_8));
        // Why: kept beside the hash manifest so an older app can refuse a newer backup.
        Files.write(backupDirectory.resolve(SCHEMA_VERSION_FILE),
                Integer.toString(this.currentSchemaVersion()).getBytes(StandardCharsets.UTF_8));
    }

    private void appendEntry(StringBuilder contents, String relative, Path file) throws Exception {
        String hash = HexFormat.of().formatHex(this.attachmentStore.hash(file));
        contents.append(hash);
        contents.append("  ");
        contents.append(relative);
        contents.append('\n');
    }

    private void collectFiles(File directory, List<File> files) {
        File[] entries = directory.listFiles();
        if (entries == null) {
            return;
        }
        for (int index = 0; index < entries.length; index++) {
            File entry = entries[index];
            // Why: a symlink inside the root must not reach outside files.
            if (Files.isSymbolicLink(entry.toPath())) {
                continue;
            }
            if (entry.isDirectory()) {
                this.collectFiles(entry, files);
            } else {
                files.add(entry);
            }
        }
    }

    private void rotate(Path destinationDirectory) {
        File[] entries = destinationDirectory.toFile().listFiles();
        if (entries == null) {
            return;
        }
        ArrayList<File> backups = new ArrayList<File>();
        for (int index = 0; index < entries.length; index++) {
            File entry = entries[index];
            if (entry.isDirectory() && entry.getName().startsWith("backup-")) {
                backups.add(entry);
            }
        }
        Collections.sort(backups, new BackupNameOrder());
        // Why: a partial newer folder must never make rotation delete the newest good backup.
        int newestValid = -1;
        for (int index = backups.size() - 1; index >= 0; index--) {
            if (this.isValidBackup(backups.get(index).toPath())) {
                newestValid = index;
                break;
            }
        }
        for (int index = 0; index < backups.size() - this.keepCount; index++) {
            if (index == newestValid) {
                continue;
            }
            this.deleteTree(backups.get(index));
        }
    }

    private void deleteTree(File file) {
        if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int index = 0; index < children.length; index++) {
                    this.deleteTree(children[index]);
                }
            }
        }
        file.delete();
    }

    private static void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original restore error.
            }
        }
    }
}
