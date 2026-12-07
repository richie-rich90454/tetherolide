package com.tetherolide.diagnostics;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.storage.BackupService;
import com.tetherolide.storage.Database;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * The local checks run by the diagnostics self-test.
 *
 * <p>Nothing here touches the network and no check reports credentials, endpoint
 * values, or file contents. Each check is independent: a missing dependency is a
 * SKIP, a broken one is a FAIL.</p>
 */
public final class SelfTestChecks {

    private static final String MIGRATION_MANIFEST = "database/migrations/migrations.txt";
    private static final String CRASH_PREFIX = "crash-";
    private static final String CRASH_SUFFIX = ".txt";

    private final Database database;
    private final Path dataDirectory;
    private final Path pluginDirectory;
    private final ArrayList<ProviderAccount> providerAccounts;

    public SelfTestChecks(Database databaseValue, Path dataDirectoryValue,
                          Path pluginDirectoryValue, List<ProviderAccount> providerAccountsValue) {
        this.database = databaseValue;
        this.dataDirectory = dataDirectoryValue;
        this.pluginDirectory = pluginDirectoryValue;
        this.providerAccounts = new ArrayList<ProviderAccount>();
        if (providerAccountsValue != null) {
            for (int index = 0; index < providerAccountsValue.size(); index++) {
                ProviderAccount account = providerAccountsValue.get(index);
                if (account != null) {
                    this.providerAccounts.add(account);
                }
            }
        }
    }

    /** Adds every check to the runner in a stable order. */
    public void addTo(SelfTestRunner runner) {
        if (runner == null) {
            return;
        }
        runner.add(new DatabaseIntegrityCheck(this.database));
        runner.add(new StorageCheck(this.dataDirectory));
        runner.add(new BackupCheck(this.database));
        runner.add(new PluginDirectoryCheck(this.pluginDirectory));
        runner.add(new ProviderConfigCheck(this.providerAccounts));
        runner.add(new MigrationStateCheck(this.database));
        runner.add(new CrashDirectoryCheck(this.dataDirectory));
    }

    private static void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // Why: a failed close must not hide the check result.
            }
        }
    }

    private static void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // Why: cleanup must not turn a passing check into a failure.
        }
    }

    private static void deleteTree(Path root) {
        if (root == null) {
            return;
        }
        try {
            if (Files.isDirectory(root)) {
                DirectoryStream<Path> stream = Files.newDirectoryStream(root);
                try {
                    for (Path child : stream) {
                        deleteTree(child);
                    }
                } finally {
                    stream.close();
                }
            }
            Files.deleteIfExists(root);
        } catch (IOException ignored) {
            // Why: a leftover temp folder is retried by the OS, not reported as a failure.
        }
    }

    /** Answers a simple query and reads the migration history table. */
    private static final class DatabaseIntegrityCheck implements SelfTestCheck {

        private final Database database;

        DatabaseIntegrityCheck(Database databaseValue) {
            this.database = databaseValue;
        }

        public String name() {
            return "Database integrity";
        }

        public SelfTestOutcome run() {
            if (this.database == null) {
                return SelfTestOutcome.skip("No database is available.");
            }
            Connection connection = null;
            try {
                connection = this.database.connection();
                Statement statement = connection.createStatement();
                try {
                    ResultSet result = statement.executeQuery("SELECT 1");
                    if (!result.next() || result.getInt(1) != 1) {
                        return SelfTestOutcome.fail("The database did not answer a simple query.");
                    }
                } finally {
                    statement.close();
                }
                PreparedStatement versions = connection.prepareStatement(
                    "SELECT COUNT(*) FROM schema_version");
                try {
                    ResultSet result = versions.executeQuery();
                    if (!result.next()) {
                        return SelfTestOutcome.fail("Migration history is unreadable.");
                    }
                    return SelfTestOutcome.pass("Database answers queries; "
                        + result.getInt(1) + " migration(s) recorded.");
                } finally {
                    versions.close();
                }
            } catch (SQLException error) {
                return SelfTestOutcome.fail("Database check failed: " + error.getMessage());
            } finally {
                closeQuietly(connection);
            }
        }
    }

    /** Writes, reads back and removes one small file in the data directory. */
    private static final class StorageCheck implements SelfTestCheck {

        private final Path directory;

        StorageCheck(Path directoryValue) {
            this.directory = directoryValue;
        }

        public String name() {
            return "Storage";
        }

        public SelfTestOutcome run() {
            if (this.directory == null) {
                return SelfTestOutcome.skip("No data directory is configured.");
            }
            Path file = null;
            try {
                Files.createDirectories(this.directory);
                file = Files.createTempFile(this.directory, "selftest-", ".tmp");
                byte[] written = "tetherolide-selftest".getBytes(StandardCharsets.UTF_8);
                Files.write(file, written);
                byte[] read = Files.readAllBytes(file);
                if (read.length != written.length) {
                    return SelfTestOutcome.fail("Storage read back a different length.");
                }
                return SelfTestOutcome.pass("Storage is readable and writable.");
            } catch (Exception error) {
                return SelfTestOutcome.fail("Storage check failed: " + error.getMessage());
            } finally {
                deleteQuietly(file);
            }
        }
    }

    /** Creates and verifies a real backup in a temporary folder, then removes it. */
    private static final class BackupCheck implements SelfTestCheck {

        private final Database database;

        BackupCheck(Database databaseValue) {
            this.database = databaseValue;
        }

        public String name() {
            return "Backup create and verify";
        }

        public SelfTestOutcome run() {
            if (this.database == null) {
                return SelfTestOutcome.skip("No database is available.");
            }
            Path temporary = null;
            try {
                temporary = Files.createTempDirectory("tetherolide-selftest-backup-");
                BackupService backups = new BackupService(this.database);
                Path backup = backups.backup(temporary);
                backups.verify(backup);
                return SelfTestOutcome.pass("Created and verified a temporary backup.");
            } catch (Exception error) {
                return SelfTestOutcome.fail("Backup check failed: " + error.getMessage());
            } finally {
                deleteTree(temporary);
            }
        }
    }

    /** Confirms the plugin folder exists, is readable and can be listed. */
    private static final class PluginDirectoryCheck implements SelfTestCheck {

        private final Path directory;

        PluginDirectoryCheck(Path directoryValue) {
            this.directory = directoryValue;
        }

        public String name() {
            return "Plugin directory";
        }

        public SelfTestOutcome run() {
            if (this.directory == null) {
                return SelfTestOutcome.skip("No plugin directory is configured.");
            }
            if (!Files.exists(this.directory)) {
                return SelfTestOutcome.skip("Plugin directory does not exist yet.");
            }
            if (!Files.isDirectory(this.directory)) {
                return SelfTestOutcome.fail("The plugin path is not a directory.");
            }
            if (!Files.isReadable(this.directory)) {
                return SelfTestOutcome.fail("The plugin directory is not readable.");
            }
            int entries = 0;
            try {
                DirectoryStream<Path> stream = Files.newDirectoryStream(this.directory);
                try {
                    for (Path entry : stream) {
                        entries++;
                    }
                } finally {
                    stream.close();
                }
            } catch (IOException error) {
                return SelfTestOutcome.fail("Could not list the plugin directory.");
            }
            return SelfTestOutcome.pass("Plugin directory is readable ("
                + entries + " entries).");
        }
    }

    /** Validates endpoint shape without contacting anything or echoing the endpoint. */
    private static final class ProviderConfigCheck implements SelfTestCheck {

        private final ArrayList<ProviderAccount> accounts;

        ProviderConfigCheck(ArrayList<ProviderAccount> accountsValue) {
            this.accounts = accountsValue;
        }

        public String name() {
            return "Provider configuration";
        }

        public SelfTestOutcome run() {
            if (this.accounts.isEmpty()) {
                return SelfTestOutcome.skip("No provider accounts are configured.");
            }
            int invalid = 0;
            for (int index = 0; index < this.accounts.size(); index++) {
                if (!isSane(this.accounts.get(index).getEndpoint())) {
                    invalid++;
                }
            }
            if (invalid > 0) {
                return SelfTestOutcome.fail(invalid + " of " + this.accounts.size()
                    + " provider account(s) have an invalid endpoint configuration.");
            }
            return SelfTestOutcome.pass(this.accounts.size()
                + " provider account(s) have a valid endpoint configuration.");
        }

        private static boolean isSane(String endpoint) {
            if (endpoint == null || endpoint.trim().length() == 0) {
                return false;
            }
            try {
                URI uri = new URI(endpoint.trim());
                String scheme = uri.getScheme();
                if (scheme == null
                        || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                    return false;
                }
                if (uri.getHost() == null) {
                    return false;
                }
                // Why: credentials embedded in a URL are both insecure and easy to leak.
                return uri.getUserInfo() == null;
            } catch (URISyntaxException error) {
                return false;
            }
        }
    }

    /** Compares the applied schema versions with the scripts shipped on the classpath. */
    private static final class MigrationStateCheck implements SelfTestCheck {

        private final Database database;

        MigrationStateCheck(Database databaseValue) {
            this.database = databaseValue;
        }

        public String name() {
            return "Migration state";
        }

        public SelfTestOutcome run() {
            if (this.database == null) {
                return SelfTestOutcome.skip("No database is available.");
            }
            List<Integer> manifest = manifestVersions();
            if (manifest.isEmpty()) {
                return SelfTestOutcome.skip("No migration manifest is available.");
            }
            List<Integer> applied;
            try {
                applied = appliedVersions(this.database);
            } catch (SQLException error) {
                return SelfTestOutcome.fail("Migration history is unreadable: "
                    + error.getMessage());
            }
            int missing = 0;
            for (int index = 0; index < manifest.size(); index++) {
                if (!applied.contains(manifest.get(index))) {
                    missing++;
                }
            }
            int extra = 0;
            for (int index = 0; index < applied.size(); index++) {
                if (!manifest.contains(applied.get(index))) {
                    extra++;
                }
            }
            if (extra > 0) {
                return SelfTestOutcome.fail("The database has " + extra
                    + " migration(s) this application does not ship.");
            }
            if (missing > 0) {
                return SelfTestOutcome.fail("The database is missing " + missing + " of "
                    + manifest.size() + " migration(s).");
            }
            return SelfTestOutcome.pass("All " + manifest.size() + " migration(s) are applied.");
        }

        private static List<Integer> appliedVersions(Database database) throws SQLException {
            ArrayList<Integer> versions = new ArrayList<Integer>();
            Connection connection = null;
            try {
                connection = database.connection();
                PreparedStatement statement = connection.prepareStatement(
                    "SELECT version FROM schema_version ORDER BY version");
                try {
                    ResultSet result = statement.executeQuery();
                    while (result.next()) {
                        versions.add(Integer.valueOf(result.getInt(1)));
                    }
                } finally {
                    statement.close();
                }
            } finally {
                closeQuietly(connection);
            }
            return versions;
        }

        private static List<Integer> manifestVersions() {
            ArrayList<Integer> versions = new ArrayList<Integer>();
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            if (loader == null) {
                loader = SelfTestChecks.class.getClassLoader();
            }
            InputStream stream = loader.getResourceAsStream(MIGRATION_MANIFEST);
            if (stream == null) {
                return versions;
            }
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8));
            try {
                String line = reader.readLine();
                while (line != null) {
                    String name = line.trim();
                    if (name.length() > 0 && !name.startsWith("#")) {
                        int version = versionOf(name);
                        if (version > 0) {
                            versions.add(Integer.valueOf(version));
                        }
                    }
                    line = reader.readLine();
                }
            } catch (IOException error) {
                return new ArrayList<Integer>();
            } finally {
                try {
                    reader.close();
                } catch (IOException ignored) {
                    // Why: the manifest stream is classpath-only and needs no recovery.
                }
            }
            return versions;
        }

        private static int versionOf(String name) {
            if (name.length() < 2 || name.charAt(0) != 'V') {
                return -1;
            }
            int end = 1;
            while (end < name.length() && Character.isDigit(name.charAt(end))) {
                end++;
            }
            if (end == 1) {
                return -1;
            }
            try {
                return Integer.parseInt(name.substring(1, end));
            } catch (NumberFormatException error) {
                return -1;
            }
        }
    }

    /** Reports whether the crash-report folder exists, is readable and how much it holds. */
    private static final class CrashDirectoryCheck implements SelfTestCheck {

        private final Path dataDirectory;

        CrashDirectoryCheck(Path dataDirectoryValue) {
            this.dataDirectory = dataDirectoryValue;
        }

        public String name() {
            return "Crash reports";
        }

        public SelfTestOutcome run() {
            if (this.dataDirectory == null) {
                return SelfTestOutcome.skip("No data directory is configured.");
            }
            Path directory = this.dataDirectory.resolve(CrashReporter.REPORTS_FOLDER);
            if (!Files.exists(directory)) {
                return SelfTestOutcome.pass("No crash reports directory yet.");
            }
            if (!Files.isDirectory(directory)) {
                return SelfTestOutcome.fail("The crash report path is not a directory.");
            }
            if (!Files.isReadable(directory)) {
                return SelfTestOutcome.fail("The crash report directory is not readable.");
            }
            int reports = 0;
            long bytes = 0L;
            try {
                DirectoryStream<Path> stream = Files.newDirectoryStream(directory);
                try {
                    for (Path entry : stream) {
                        String name = entry.getFileName().toString();
                        if (name.startsWith(CRASH_PREFIX) && name.endsWith(CRASH_SUFFIX)
                                && Files.isRegularFile(entry)) {
                            reports++;
                            bytes += Files.size(entry);
                        }
                    }
                } finally {
                    stream.close();
                }
            } catch (IOException error) {
                return SelfTestOutcome.fail("Could not list the crash report directory.");
            }
            return SelfTestOutcome.pass(reports + " crash report(s) retained ("
                + (bytes / 1024L) + " KiB).");
        }
    }
}
