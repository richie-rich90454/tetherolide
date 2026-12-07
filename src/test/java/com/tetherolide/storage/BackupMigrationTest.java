package com.tetherolide.storage;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Backup manifests, schema migration on restore, and crash-partial recovery. */
public final class BackupMigrationTest {

    private static final String SCHEMA_FILE = "schema-version.txt";

    @TempDir
    Path directory;

    private Database database;

    private static int manifestSize() throws java.io.IOException {
        InputStream stream = BackupMigrationTest.class.getResourceAsStream(
            "/database/migrations/migrations.txt");
        if (stream == null) {
            throw new IllegalStateException("migration manifest is missing");
        }
        try {
            java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(stream, StandardCharsets.UTF_8));
            int count = 0;
            String line = reader.readLine();
            while (line != null) {
                String trimmed = line.trim();
                if (trimmed.length() > 0 && !trimmed.startsWith("#")) {
                    count++;
                }
                line = reader.readLine();
            }
            return count;
        } finally {
            stream.close();
        }
    }

    @AfterEach
    public void tearDown() {
        if (this.database != null) {
            this.database.close();
        }
    }

    @Test
    public void manifestRecordsTheSchemaVersion() throws Exception {
        this.database = new Database(this.directory.resolve("database"));
        this.database.migrate();
        BackupService service = new BackupService(this.database,
                this.directory.resolve("attachments"));

        Path backup = service.backup(this.directory.resolve("backups"));
        String version = new String(Files.readAllBytes(backup.resolve(SCHEMA_FILE)),
                StandardCharsets.UTF_8).trim();
        // Derived from the manifest so a new migration never leaves this assertion stale.
        Assertions.assertEquals(Integer.toString(manifestSize()), version);
        Assertions.assertTrue(Files.exists(backup.resolve("manifest.txt")));
    }

    @Test
    public void olderSchemaRestoreAppliesPendingMigrations() throws Exception {
        Path source = this.directory.resolve("database");
        this.database = new Database(source);
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(new ThreeMigrationsLoader(original));
            this.database.migrate();
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
        new SettingRepository(this.database).put("theme", "legacy-dark");
        BackupService service = new BackupService(this.database,
                this.directory.resolve("attachments"));
        Path backup = service.backup(this.directory.resolve("backups"));

        Path restoredDirectory = this.directory.resolve("restored");
        service.restore(backup, restoredDirectory);

        Database restored = new Database(restoredDirectory);
        try {
            Assertions.assertEquals(8, countVersions(restored));
            Assertions.assertEquals("legacy-dark",
                    new SettingRepository(restored).get("theme", "missing"));
        } finally {
            restored.close();
        }
    }

    @Test
    public void newerSchemaInManifestIsRefused() throws Exception {
        this.database = new Database(this.directory.resolve("database"));
        this.database.migrate();
        BackupService service = new BackupService(this.database,
                this.directory.resolve("attachments"));
        Path backup = service.backup(this.directory.resolve("backups"));
        rewriteSchemaVersion(backup, 99);

        Path target = this.directory.resolve("newer-target");
        IllegalStateException error = Assertions.assertThrows(IllegalStateException.class,
                new RestoreAction(service, backup, target));
        Assertions.assertTrue(error.getMessage().contains("newer than this application supports"),
                error.getMessage());
        Assertions.assertFalse(Files.exists(target));
    }

    @Test
    public void newerRestoredDatabaseIsRefusedWithAClearMessage() throws Exception {
        this.database = new Database(this.directory.resolve("database"));
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(new NineMigrationsLoader(original));
            this.database.migrate();
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
        BackupService service = new BackupService(this.database,
                this.directory.resolve("attachments"));
        Path backup = service.backup(this.directory.resolve("backups"));
        // Hide the newer version from the manifest so only the restored database reveals it.
        rewriteSchemaVersion(backup, 8);

        Path target = this.directory.resolve("newer-database-target");
        IllegalStateException error = Assertions.assertThrows(IllegalStateException.class,
                new RestoreAction(service, backup, target));
        Assertions.assertTrue(error.getMessage().contains("Restored backup schema version 9"),
                error.getMessage());
        Assertions.assertFalse(Files.exists(target));
    }

    @Test
    public void partialBackupDirectoriesAreQuarantined() throws Exception {
        this.database = new Database(this.directory.resolve("database"));
        BackupService service = new BackupService(this.database,
                this.directory.resolve("attachments"));
        Path destination = this.directory.resolve("backups");
        Path missingManifest = destination.resolve("backup-1");
        Files.createDirectories(missingManifest);
        Files.write(missingManifest.resolve("database.sql"), "half".getBytes(StandardCharsets.UTF_8));
        Path missingSql = destination.resolve("backup-2");
        Files.createDirectories(missingSql);
        Files.write(missingSql.resolve("manifest.txt"), "half".getBytes(StandardCharsets.UTF_8));

        Assertions.assertEquals(2, service.recover(destination));
        Assertions.assertFalse(Files.exists(missingManifest));
        Assertions.assertFalse(Files.exists(missingSql));
        Assertions.assertTrue(Files.exists(destination.resolve(".partial-backup-1")));
        Assertions.assertTrue(Files.exists(destination.resolve(".partial-backup-2")));
    }

    private static int countVersions(Database target) throws Exception {
        Connection connection = target.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM schema_version");
            try {
                ResultSet result = statement.executeQuery();
                Assertions.assertTrue(result.next());
                return result.getInt(1);
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private static void rewriteSchemaVersion(Path backup, int version) throws Exception {
        Files.write(backup.resolve(SCHEMA_FILE), Integer.toString(version).getBytes(StandardCharsets.UTF_8));
    }

    private static final class ThreeMigrationsLoader extends ClassLoader {

        ThreeMigrationsLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            if ("database/migrations/migrations.txt".equals(name)) {
                String manifest = "V1__initial.sql\nV2__knowledge.sql\nV3__projects.sql\n";
                return new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8));
            }
            return super.getResourceAsStream(name);
        }
    }

    private static final class NineMigrationsLoader extends ClassLoader {

        NineMigrationsLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            if ("database/migrations/migrations.txt".equals(name)) {
                StringBuilder manifest = new StringBuilder();
                for (int version = 1; version <= 9; version++) {
                    if (version == 9) {
                        manifest.append("V9__fake.sql\n");
                    } else {
                        manifest.append("V").append(version).append("__").append(nameOf(version))
                                .append(".sql\n");
                    }
                }
                return new ByteArrayInputStream(manifest.toString().getBytes(StandardCharsets.UTF_8));
            }
            if ("database/migrations/V9__fake.sql".equals(name)) {
                return new ByteArrayInputStream(new byte[0]);
            }
            return super.getResourceAsStream(name);
        }

        private static String nameOf(int version) {
            if (version == 1) {
                return "initial";
            }
            if (version == 2) {
                return "knowledge";
            }
            if (version == 3) {
                return "projects";
            }
            if (version == 4) {
                return "knowledge_library_state";
            }
            if (version == 5) {
                return "model_capability_knowledge";
            }
            if (version == 6) {
                return "model_metadata";
            }
            if (version == 7) {
                return "checkpoint_idempotency";
            }
            return "workspace_schema";
        }
    }

    private static final class RestoreAction implements org.junit.jupiter.api.function.Executable {

        private final BackupService service;
        private final Path backup;
        private final Path target;

        RestoreAction(BackupService serviceValue, Path backupValue, Path targetValue) {
            this.service = serviceValue;
            this.backup = backupValue;
            this.target = targetValue;
        }

        @Override
        public void execute() {
            this.service.restore(this.backup, this.target);
        }
    }
}
