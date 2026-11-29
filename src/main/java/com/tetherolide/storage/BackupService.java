package com.tetherolide.storage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;

/** Creates consistent online H2 backups with hashed attachment manifests. */
public final class BackupService {

    private static final int DEFAULT_KEEP_COUNT = 5;
    private static final String ATTACHMENT_PREFIX = "attachments/";

    private final Database database;
    private final Path attachmentsRoot;
    private final AttachmentStore attachmentStore;
    private final int keepCount;

    public BackupService(Database database) {
        this(database, database.dataDirectory().resolve("attachments"), DEFAULT_KEEP_COUNT);
    }

    public BackupService(Database database, Path attachmentsRoot) {
        this(database, attachmentsRoot, DEFAULT_KEEP_COUNT);
    }

    public BackupService(Database database, Path attachmentsRoot, int keepCount) {
        this.database = database;
        this.attachmentsRoot = attachmentsRoot.toAbsolutePath().normalize();
        this.attachmentStore = new AttachmentStore(this.attachmentsRoot, database);
        this.keepCount = keepCount < 1 ? 1 : keepCount;
    }

    /** Writes one backup directory and returns its path. */
    public Path backup(Path destinationDirectory) {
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

            Path sqlFile = backupDirectory.resolve("database.sql");
            this.writeDatabaseBackup(sqlFile);
            this.writeManifest(backupDirectory, sqlFile);
            this.rotate(destinationDirectory);
            return backupDirectory;
        } catch (SQLException error) {
            throw new IllegalStateException("Database backup failed: " + error.getMessage(), error);
        } catch (Exception error) {
            throw new IllegalStateException("Backup failed: " + error.getMessage(), error);
        }
    }

    /** Verifies that every file listed in the manifest still has its recorded hash. */
    public void verify(Path backupDirectory) {
        Path manifest = backupDirectory.resolve("manifest.txt");
        List<String> lines;
        try {
            lines = Files.readAllLines(manifest, StandardCharsets.UTF_8);
        } catch (Exception error) {
            throw new IllegalStateException("Could not read backup manifest: " + manifest, error);
        }
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            int split = line.indexOf("  ");
            if (split < 0) {
                throw new IllegalStateException("Malformed backup manifest entry: " + line);
            }
            String expected = line.substring(0, split);
            String relative = line.substring(split + 2);
            Path file;
            if (relative.startsWith(ATTACHMENT_PREFIX)) {
                file = this.attachmentsRoot.resolve(relative.substring(ATTACHMENT_PREFIX.length()));
            } else {
                file = backupDirectory.resolve(relative);
            }
            if (!Files.exists(file)) {
                throw new IllegalStateException("Backup file is missing: " + file);
            }
            String actual;
            try {
                actual = HexFormat.of().formatHex(this.attachmentStore.hash(file));
            } catch (Exception error) {
                throw new IllegalStateException("Could not hash backup file: " + file, error);
            }
            if (!expected.equals(actual)) {
                throw new IllegalStateException("Backup hash mismatch for " + relative);
            }
        }
    }

    private void writeDatabaseBackup(Path sqlFile) throws SQLException {
        Connection connection = this.database.connection();
        try {
            Statement statement = JdbcSupport.statement(connection);
            try {
                String path = sqlFile.toAbsolutePath().toString().replace('\\', '/').replace("'", "''");
                statement.execute("BACKUP TO '" + path + "'");
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private void writeManifest(Path backupDirectory, Path sqlFile) throws Exception {
        StringBuilder contents = new StringBuilder();
        this.appendEntry(contents, "database.sql", sqlFile);
        ArrayList<File> files = new ArrayList<File>();
        this.collectFiles(this.attachmentsRoot.toFile(), files);
        for (int index = 0; index < files.size(); index++) {
            File file = files.get(index);
            String key = this.attachmentsRoot.relativize(file.toPath()).toString().replace('\\', '/');
            this.appendEntry(contents, ATTACHMENT_PREFIX + key, file.toPath());
        }
        Files.write(backupDirectory.resolve("manifest.txt"),
                contents.toString().getBytes(StandardCharsets.UTF_8));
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
        for (int index = 0; index < backups.size() - this.keepCount; index++) {
            this.deleteTree(backups.get(index));
        }
    }

    private void deleteTree(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int index = 0; index < children.length; index++) {
                    this.deleteTree(children[index]);
                }
            }
        }
        file.delete();
    }
}
