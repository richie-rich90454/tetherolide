package com.tetherolide.storage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A crafted backup with a self-consistent manifest must not execute SQL side effects. */
public final class BackupRestoreSecurityTest {

    @TempDir
    Path directory;

    private Database database;
    private BackupService service;

    @BeforeEach
    public void setUp() throws Exception {
        this.database = new Database(this.directory.resolve("database"));
        this.database.migrate();
        this.service = new BackupService(this.database, this.directory.resolve("attachments"));
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    @Test
    public void craftedBackupCannotCreateOrCallAnAlias() throws Exception {
        Path backup = this.service.backup(this.directory.resolve("backups"));
        Path marker = this.directory.resolve("alias-ran.txt");
        String markerPath = marker.toAbsolutePath().toString().replace('\\', '/');
        String source = "void run() throws java.io.IOException { "
                + "java.nio.file.Files.writeString(java.nio.file.Path.of(\"" + markerPath
                + "\"), \"owned\"); }";
        this.appendAndRehash(backup, "\nCREATE ALIAS TETHEROLIDE_PWN AS '" + source + "';\n"
                + "CALL TETHEROLIDE_PWN();\n");

        Path target = this.directory.resolve("restored-alias");
        IllegalStateException error = Assertions.assertThrows(IllegalStateException.class,
                new RestoreAction(this.service, backup, target));
        Assertions.assertTrue(error.getMessage().contains("not safe to restore"),
                error.getMessage());
        Assertions.assertFalse(Files.exists(marker), "CREATE ALIAS executed its Java code");
        Assertions.assertFalse(Files.exists(target.resolve("tetherolide.mv.db")));
    }

    @Test
    public void craftedBackupCannotRunNestedScript() throws Exception {
        Path backup = this.service.backup(this.directory.resolve("backups"));
        Path injected = this.directory.resolve("injected.sql");
        Files.write(injected, "CREATE TABLE INJECTED (ID INT);".getBytes(StandardCharsets.UTF_8));
        String injectedPath = injected.toAbsolutePath().toString().replace('\\', '/');
        this.appendAndRehash(backup, "\nRUNSCRIPT FROM '" + injectedPath + "';\n");

        Path target = this.directory.resolve("restored-runscript");
        IllegalStateException error = Assertions.assertThrows(IllegalStateException.class,
                new RestoreAction(this.service, backup, target));
        Assertions.assertTrue(error.getMessage().contains("not safe to restore"),
                error.getMessage());
        Assertions.assertFalse(Files.exists(target.resolve("tetherolide.mv.db")));
    }

    @Test
    public void craftedBackupCannotLinkAnExternalTable() throws Exception {
        Path backup = this.service.backup(this.directory.resolve("backups"));
        Path external = this.directory.resolve("external");
        Files.createDirectories(external);
        Database other = new Database(external);
        try {
            other.migrate();
        } finally {
            other.close();
        }
        String url = "jdbc:h2:file:"
                + external.resolve("tetherolide").toAbsolutePath().toString().replace('\\', '/');
        this.appendAndRehash(backup, "\nCREATE LINKED TABLE EVIL('org.h2.Driver', '"
                + url + "', 'tetherolide', '', 'SETTINGS');\n");

        Path target = this.directory.resolve("restored-linked");
        IllegalStateException error = Assertions.assertThrows(IllegalStateException.class,
                new RestoreAction(this.service, backup, target));
        Assertions.assertTrue(error.getMessage().contains("not safe to restore"),
                error.getMessage());
    }

    private void appendAndRehash(Path backup, String extra) throws Exception {
        Path sql = backup.resolve("database.sql");
        Files.write(sql, extra.getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(sql));
        String hash = HexFormat.of().formatHex(digest);
        Path manifest = backup.resolve("manifest.txt");
        List<String> lines = Files.readAllLines(manifest, StandardCharsets.UTF_8);
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            int split = line.indexOf("  ");
            if (split >= 0 && "database.sql".equals(line.substring(split + 2))) {
                lines.set(index, hash + "  database.sql");
            }
        }
        Files.write(manifest, lines, StandardCharsets.UTF_8);
    }

    /** Named callback used because lambdas are prohibited by the project style. */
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
