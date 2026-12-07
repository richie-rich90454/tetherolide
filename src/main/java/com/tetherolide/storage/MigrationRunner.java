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

    private void backupBeforeMigration(Database database) {
        Path databaseFile = database.dataDirectory().resolve(DATABASE_FILE);
        if (Files.exists(databaseFile)) {
            new BackupService(database).backup(database.dataDirectory().resolve("backups"));
        }
    }

    private void apply(Database database, MigrationScript script) {
        List<String> statements = this.splitStatements(script.sql());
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

    private List<String> splitStatements(String sql) {
        ArrayList<String> statements = new ArrayList<String>();
        StringBuilder current = new StringBuilder();
        boolean inQuote = false;
        for (int index = 0; index < sql.length(); index++) {
            char character = sql.charAt(index);
            if (character == '\'') {
                if (inQuote && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append(character);
                    index++;
                } else {
                    inQuote = !inQuote;
                    current.append(character);
                }
            } else if (character == ';' && !inQuote) {
                String statement = current.toString().trim();
                if (statement.length() > 0) {
                    statements.add(statement);
                }
                current.setLength(0);
            } else {
                current.append(character);
            }
        }
        String last = current.toString().trim();
        if (last.length() > 0) {
            statements.add(last);
        }
        return statements;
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
}
