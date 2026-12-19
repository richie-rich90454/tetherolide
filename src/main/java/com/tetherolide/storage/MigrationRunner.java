package com.tetherolide.storage;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Applies ordered SQL migrations from the classpath with checksum verification. */
public final class MigrationRunner {

    private static final String MANIFEST = "database/migrations/migrations.txt";
    private static final String PREFIX = "database/migrations/";
    private static final String DATABASE_FILE = "tetherolide.mv.db";

    /** Applies every script whose version has not yet been recorded. */
    public void migrate(Database database) {
        List<MigrationScript> scripts = this.loadScripts();
        this.ensureVersionTable(database);
        Map<Integer, String> applied = this.readApplied(database);
        this.verifyApplied(scripts, applied);

        List<MigrationScript> pending = new ArrayList<MigrationScript>();
        for (int index = 0; index < scripts.size(); index++) {
            MigrationScript script = scripts.get(index);
            if (!applied.containsKey(Integer.valueOf(script.version()))) {
                pending.add(script);
            }
        }
        if (pending.size() == 0) {
            return;
        }
        this.recoverInterrupted(database, pending);
        this.backupBeforeMigration(database);

        for (int index = 0; index < pending.size(); index++) {
            this.apply(database, pending.get(index));
        }
    }

    private void ensureVersionTable(Database database) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(database);
            Statement statement = JdbcSupport.statement(transaction.connection());
            try {
                statement.execute("CREATE TABLE IF NOT EXISTS schema_version ("
                        + "version INTEGER PRIMARY KEY, "
                        + "checksum VARCHAR(128) NOT NULL, "
                        + "applied_at BIGINT NOT NULL)");
                statement.execute("CREATE TABLE IF NOT EXISTS schema_migration_events ("
                        + "version INTEGER NOT NULL, "
                        + "event VARCHAR(32) NOT NULL, "
                        + "detail VARCHAR(1024), "
                        + "created_at BIGINT NOT NULL)");
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not create schema_version: " + error.getMessage(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    private Map<Integer, String> readApplied(Database database) {
        HashMap<Integer, String> applied = new HashMap<Integer, String>();
        Connection connection = null;
        try {
            connection = database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT version, checksum FROM schema_version ORDER BY version");
            try {
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    applied.put(Integer.valueOf(result.getInt(1)), result.getString(2));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read migration history: " + error.getMessage(), error);
        } finally {
            this.closeQuietly(connection);
        }
        return applied;
    }

    private void verifyApplied(List<MigrationScript> scripts, Map<Integer, String> applied) {
        HashMap<Integer, MigrationScript> byVersion = new HashMap<Integer, MigrationScript>();
        for (int index = 0; index < scripts.size(); index++) {
            MigrationScript script = scripts.get(index);
            byVersion.put(Integer.valueOf(script.version()), script);
        }
        for (int index = 0; index < scripts.size(); index++) {
            MigrationScript script = scripts.get(index);
            String checksum = applied.get(Integer.valueOf(script.version()));
            if (checksum != null && !checksum.equals(script.checksum())) {
                throw new IllegalStateException("Migration " + script.name()
                        + " was modified after it was applied; restore the original checksum " + checksum);
            }
        }
        for (Map.Entry<Integer, String> entry : applied.entrySet()) {
            if (!byVersion.containsKey(entry.getKey())) {
                throw new IllegalStateException("Database has applied migration V" + entry.getKey()
                        + " but that script is not available on the classpath");
            }
        }
    }

    /**
     * Detects a migration that was interrupted after H2 auto-committed some of its DDL:
     * the script has no schema_version row, yet objects it creates already exist.
     *
     * <p>Recovery is deterministic: log a diagnostic event and retry the script.
     * {@link #idempotent(String)} rewrites its DDL to tolerate the existing objects,
     * so the retry either completes or fails again with the original error.</p>
     */
    private void recoverInterrupted(Database database, List<MigrationScript> pending) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(database);
            Connection connection = transaction.connection();
            for (int index = 0; index < pending.size(); index++) {
                MigrationScript script = pending.get(index);
                List<CreatedObject> existing = this.existingObjects(connection, script);
                if (existing.size() > 0) {
                    this.recordEvent(connection, script.version(), "INTERRUPTED",
                            "Retrying idempotently; already present without a schema_version row: "
                            + describe(existing));
                }
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException(
                    "Could not inspect interrupted migrations: " + error.getMessage(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    private List<CreatedObject> existingObjects(Connection connection, MigrationScript script)
            throws SQLException {
        List<String> statements = MigrationRunner.splitStatements(script.sql());
        ArrayList<CreatedObject> existing = new ArrayList<CreatedObject>();
        for (int index = 0; index < statements.size(); index++) {
            CreatedObject object = createdObject(statements.get(index));
            if (object == null || contains(existing, object)) {
                continue;
            }
            if (objectExists(connection, object)) {
                existing.add(object);
            }
        }
        return existing;
    }

    /** Returns the table or index a statement creates, or null for other statements. */
    private static CreatedObject createdObject(String statement) {
        String trimmed = statement.trim();
        String upper = trimmed.toUpperCase(Locale.ROOT);
        String[] tablePrefixes = {"CREATE TABLE ", "CREATE CACHED TABLE ", "CREATE MEMORY TABLE "};
        for (int index = 0; index < tablePrefixes.length; index++) {
            if (upper.startsWith(tablePrefixes[index])) {
                return new CreatedObject("TABLE", objectName(trimmed, tablePrefixes[index]));
            }
        }
        String[] indexPrefixes = {"CREATE UNIQUE INDEX ", "CREATE INDEX "};
        for (int index = 0; index < indexPrefixes.length; index++) {
            if (upper.startsWith(indexPrefixes[index])) {
                return new CreatedObject("INDEX", objectName(trimmed, indexPrefixes[index]));
            }
        }
        return null; // why: no known object prefix matched
    }

    private static String objectName(String statement, String prefix) {
        String rest = statement.substring(prefix.length()).trim();
        if (rest.toUpperCase(Locale.ROOT).startsWith("IF NOT EXISTS ")) {
            rest = rest.substring("IF NOT EXISTS ".length()).trim();
        }
        int end = 0;
        while (end < rest.length() && !Character.isWhitespace(rest.charAt(end))
                && rest.charAt(end) != '(') {
            end++;
        }
        // why: H2 stores unquoted identifiers in upper case; the migration scripts use them unquoted
        return rest.substring(0, end).toUpperCase(Locale.ROOT);
    }

    private static boolean objectExists(Connection connection, CreatedObject object)
            throws SQLException {
        String sql;
        if ("TABLE".equals(object.type())) {
            sql = "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                    + "WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME = ?";
        } else {
            sql = "SELECT COUNT(*) FROM INFORMATION_SCHEMA.INDEXES "
                    + "WHERE INDEX_SCHEMA = 'PUBLIC' AND INDEX_NAME = ?";
        }
        PreparedStatement statement = JdbcSupport.prepare(connection, sql);
        try {
            statement.setString(1, object.name());
            ResultSet result = statement.executeQuery();
            return result.next() && result.getInt(1) > 0;
        } finally {
            statement.close();
        }
    }

    private static boolean contains(List<CreatedObject> objects, CreatedObject candidate) {
        for (int index = 0; index < objects.size(); index++) {
            CreatedObject object = objects.get(index);
            if (object.type().equals(candidate.type()) && object.name().equals(candidate.name())) {
                return true;
            }
        }
        return false;
    }

    private static String describe(List<CreatedObject> objects) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < objects.size(); index++) {
            if (index > 0) {
                text.append(", ");
            }
            text.append(objects.get(index).type()).append(' ').append(objects.get(index).name());
        }
        return text.toString();
    }

    private void recordEvent(Connection connection, int version, String event, String detail)
            throws SQLException {
        String bounded = detail.length() > 1000 ? detail.substring(0, 1000) : detail;
        PreparedStatement insert = JdbcSupport.prepare(connection,
                "INSERT INTO schema_migration_events (version, event, detail, created_at) "
                + "VALUES (?, ?, ?, ?)");
        try {
            insert.setInt(1, version);
            insert.setString(2, event);
            insert.setString(3, bounded);
            insert.setLong(4, System.currentTimeMillis());
            insert.executeUpdate();
        } finally {
            insert.close();
        }
    }

    private void backupBeforeMigration(Database database) {
        Path databaseFile = database.dataDirectory().resolve(DATABASE_FILE);
        if (Files.exists(databaseFile)) {
            new BackupService(database).backup(database.dataDirectory().resolve("backups"));
        }
    }

    private void apply(Database database, MigrationScript script) {
        List<String> statements = MigrationRunner.splitStatements(script.sql());
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(database);
            Connection connection = transaction.connection();
            for (int index = 0; index < statements.size(); index++) {
                Statement statement = JdbcSupport.statement(connection);
                try {
                    statement.execute(this.idempotent(statements.get(index)));
                } finally {
                    statement.close();
                }
            }
            PreparedStatement insert = JdbcSupport.prepare(connection,
                    "INSERT INTO schema_version (version, checksum, applied_at) VALUES (?, ?, ?)");
            try {
                insert.setInt(1, script.version());
                insert.setString(2, script.checksum());
                insert.setLong(3, System.currentTimeMillis());
                insert.executeUpdate();
            } finally {
                insert.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Migration " + script.name() + " failed: " + error.getMessage(), error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    /**
     * Rewrites DDL so a migration interrupted after some statements were auto-committed
     * by H2 can run again without failing on objects that already exist.
     *
     * <p>Data statements are left untouched; the checksum stored in schema_version still
     * verifies the original script bytes.</p>
     */
    private String idempotent(String statement) {
        String trimmed = statement.trim();
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (upper.startsWith("CREATE UNIQUE INDEX ")) {
            return "CREATE UNIQUE INDEX IF NOT EXISTS "
                    + trimmed.substring("CREATE UNIQUE INDEX ".length());
        }
        if (upper.startsWith("CREATE INDEX ")) {
            return "CREATE INDEX IF NOT EXISTS " + trimmed.substring("CREATE INDEX ".length());
        }
        if (upper.startsWith("CREATE TABLE ")) {
            return "CREATE TABLE IF NOT EXISTS " + trimmed.substring("CREATE TABLE ".length());
        }
        if (upper.startsWith("CREATE CACHED TABLE ")) {
            return "CREATE CACHED TABLE IF NOT EXISTS "
                    + trimmed.substring("CREATE CACHED TABLE ".length());
        }
        if (upper.startsWith("CREATE MEMORY TABLE ")) {
            return "CREATE MEMORY TABLE IF NOT EXISTS "
                    + trimmed.substring("CREATE MEMORY TABLE ".length());
        }
        if (upper.startsWith("ALTER TABLE ")) {
            int add = upper.indexOf(" ADD ");
            if (add < 0) {
                return statement;
            }
            String after = upper.substring(add + " ADD ".length());
            if (after.startsWith("COLUMN IF NOT EXISTS") || after.startsWith("CONSTRAINT IF NOT EXISTS")) {
                return statement;
            }
            if (after.startsWith("COLUMN ")) {
                int split = add + " ADD COLUMN ".length();
                return trimmed.substring(0, split) + "IF NOT EXISTS " + trimmed.substring(split);
            }
            if (after.startsWith("CONSTRAINT ")) {
                int split = add + " ADD CONSTRAINT ".length();
                return trimmed.substring(0, split) + "IF NOT EXISTS " + trimmed.substring(split);
            }
            return trimmed.substring(0, add + " ADD ".length()) + "COLUMN IF NOT EXISTS "
                    + trimmed.substring(add + " ADD ".length());
        }
        return statement;
    }

    /** Splits a script on top-level semicolons, ignoring comments and quoted text. */
    static List<String> splitStatements(String sql) {
        ArrayList<String> statements = new ArrayList<String>();
        StringBuilder current = new StringBuilder();
        ScanState state = new ScanState();
        for (int index = 0; index < sql.length(); index++) {
            char character = sql.charAt(index);
            char next = index + 1 < sql.length() ? sql.charAt(index + 1) : '\0';
            if (state.inLineComment) {
                consumeLineComment(character, current, state);
            } else if (state.inBlockComment) {
                index = consumeBlockComment(character, next, index, state);
            } else if (!state.inQuote && character == '-' && next == '-') {
                state.inLineComment = true;
                index++;
            } else if (!state.inQuote && character == '/' && next == '*') {
                state.inBlockComment = true;
                index++;
            } else if (character == '\'') {
                index = consumeQuote(sql, index, current, state);
            } else if (character == ';' && !state.inQuote) {
                addStatement(statements, current);
            } else {
                current.append(character);
            }
        }
        addStatement(statements, current);
        return statements;
    }

    private static void consumeLineComment(char character, StringBuilder current,
                                           ScanState state) {
        if (character == '\n') {
            state.inLineComment = false;
            current.append(character);
        }
    }

    private static int consumeBlockComment(char character, char next, int index,
                                           ScanState state) {
        if (character == '*' && next == '/') {
            state.inBlockComment = false;
            return index + 1;
        }
        return index;
    }

    private static int consumeQuote(String sql, int index, StringBuilder current,
                                    ScanState state) {
        char character = sql.charAt(index);
        if (state.inQuote && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
            // An escaped quote stays inside the literal and must be kept verbatim.
            current.append(character).append(character);
            return index + 1;
        }
        state.inQuote = !state.inQuote;
        current.append(character);
        return index;
    }

    private static void addStatement(ArrayList<String> statements, StringBuilder current) {
        String statement = current.toString().trim();
        if (statement.length() > 0) {
            statements.add(statement);
        }
        current.setLength(0);
    }

    private static final class ScanState {

        private boolean inQuote;
        private boolean inLineComment;
        private boolean inBlockComment;
    }

    private List<MigrationScript> loadScripts() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = MigrationRunner.class.getClassLoader();
        }
        InputStream manifest = loader.getResourceAsStream(MANIFEST);
        if (manifest == null) {
            throw new IllegalStateException("Missing migration manifest: " + MANIFEST);
        }
        ArrayList<MigrationScript> scripts = new ArrayList<MigrationScript>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(manifest, StandardCharsets.UTF_8));
        try {
            String line = reader.readLine();
            while (line != null) {
                String name = line.trim();
                if (name.length() > 0 && !name.startsWith("#")) {
                    scripts.add(this.readScript(loader, name));
                }
                line = reader.readLine();
            }
        } catch (Exception error) {
            throw new IllegalStateException("Could not read migration manifest: " + error.getMessage(), error);
        } finally {
            try {
                reader.close();
            } catch (Exception ignored) {
                // The manifest stream is classpath-only and needs no recovery.
            }
        }
        Collections.sort(scripts, new MigrationVersionOrder());
        for (int index = 0; index < scripts.size(); index++) {
            int expected = index + 1;
            if (scripts.get(index).version() != expected) {
                throw new IllegalStateException("Migration versions must be sequential; expected V"
                        + expected + " but found V" + scripts.get(index).version());
            }
        }
        return scripts;
    }

    private MigrationScript readScript(ClassLoader loader, String name) {
        if (!name.endsWith(".sql")) {
            throw new IllegalStateException("Migration manifest entry is not SQL: " + name);
        }
        InputStream stream = loader.getResourceAsStream(PREFIX + name);
        if (stream == null) {
            throw new IllegalStateException("Missing migration script: " + PREFIX + name);
        }
        byte[] bytes = this.readAll(stream);
        String checksum = this.checksum(bytes);
        String sql = new String(bytes, StandardCharsets.UTF_8);
        return new MigrationScript(this.versionOf(name), name, sql, checksum);
    }

    private int versionOf(String name) {
        if (name.length() < 2 || name.charAt(0) != 'V') {
            throw new IllegalStateException("Migration name must start with V and a version: " + name);
        }
        int index = 1;
        while (index < name.length() && Character.isDigit(name.charAt(index))) {
            index++;
        }
        if (index == 1) {
            throw new IllegalStateException("Migration name has no version: " + name);
        }
        return Integer.parseInt(name.substring(1, index));
    }

    private byte[] readAll(InputStream stream) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        try {
            int count = stream.read(buffer);
            while (count != -1) {
                output.write(buffer, 0, count);
                count = stream.read(buffer);
            }
            stream.close();
        } catch (Exception error) {
            throw new IllegalStateException("Could not read migration script: " + error.getMessage(), error);
        }
        return output.toByteArray();
    }

    private String checksum(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable: " + error.getMessage(), error);
        }
    }

    private void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original repository error.
            }
        }
    }

    /** A schema object a migration script creates, used to detect a partial run. */
    private static final class CreatedObject {

        private final String type;
        private final String name;

        CreatedObject(String typeValue, String nameValue) {
            this.type = typeValue;
            this.name = nameValue;
        }

        String type() {
            return this.type;
        }

        String name() {
            return this.name;
        }
    }
}
