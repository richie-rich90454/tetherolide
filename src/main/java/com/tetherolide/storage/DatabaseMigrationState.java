package com.tetherolide.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Journal for the encryption migration swap.
 *
 * <p>A swap moves database files and then writes or removes the encryption
 * marker. A crash between those steps would leave the data directory in an
 * ambiguous state, so the intent is written here first and replayed at the next
 * startup: finish when the marker already matches the target, otherwise put the
 * rollback copy back.</p>
 */
public final class DatabaseMigrationState {

    public static final String WORK_DIRECTORY = "encryption-migration";
    public static final String ROLLBACK_DIRECTORY = "rollback";
    public static final String STAGING_DIRECTORY = "staging";
    public static final String BACKUP_DIRECTORY = "pre-migration-backup";
    private static final String STATE_FILE = "state.txt";
    private static final String VERSION_LINE = "version=1";
    private static final String DATABASE_NAME = "tetherolide.mv.db";

    private DatabaseMigrationState() {
    }

    public static Path workDirectory(Path dataDirectory) {
        return dataDirectory.resolve(WORK_DIRECTORY);
    }

    public static Path rollbackDirectory(Path dataDirectory) {
        return workDirectory(dataDirectory).resolve(ROLLBACK_DIRECTORY);
    }

    public static Path stagingDirectory(Path dataDirectory) {
        return workDirectory(dataDirectory).resolve(STAGING_DIRECTORY);
    }

    public static Path backupDirectory(Path dataDirectory) {
        return workDirectory(dataDirectory).resolve(BACKUP_DIRECTORY);
    }

    public static boolean exists(Path dataDirectory) {
        return Files.isRegularFile(workDirectory(dataDirectory).resolve(STATE_FILE));
    }

    /** Records the intended final marker keyId and whether the result is encrypted. */
    public static void write(Path dataDirectory, String keyId, boolean encryptedTarget) {
        Path file = workDirectory(dataDirectory).resolve(STATE_FILE);
        String contents = VERSION_LINE + "\nkeyId=" + keyId
                + "\nencrypted=" + encryptedTarget + "\n";
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, contents.getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException("Could not write the migration journal: "
                    + error.getMessage(), error);
        }
    }

    /**
     * Replays an interrupted swap. Returns a notice when it repaired something,
     * or an empty string when there was nothing to do.
     */
    public static String recover(Path dataDirectory) {
        if (!exists(dataDirectory)) {
            return "";
        }
        Path stateFile = workDirectory(dataDirectory).resolve(STATE_FILE);
        List<String> lines;
        try {
            lines = Files.readAllLines(stateFile, StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read the migration journal: "
                    + error.getMessage(), error);
        }
        String keyId = valueOf(lines, "keyId");
        boolean encryptedTarget = Boolean.parseBoolean(valueOf(lines, "encrypted"));
        DatabaseEncryption marker = DatabaseEncryption.read(dataDirectory);
        boolean finished = encryptedTarget
                ? marker != null && marker.keyId().equals(keyId)
                : marker == null;
        if (finished) {
            clear(dataDirectory);
            return "Finished an interrupted database encryption migration.";
        }
        restoreRollback(dataDirectory);
        clear(dataDirectory);
        return "Rolled back an interrupted database encryption migration.";
    }

    public static void clear(Path dataDirectory) {
        Path work = workDirectory(dataDirectory);
        deleteTree(work.resolve(STATE_FILE).toFile());
        deleteTree(work.resolve(STAGING_DIRECTORY).toFile());
    }

    /** Copies the rollback database (and its marker, if any) back over the live files. */
    static void restoreRollback(Path dataDirectory) {
        Path rollback = rollbackDirectory(dataDirectory);
        Path database = rollback.resolve(DATABASE_NAME);
        if (!Files.isRegularFile(database)) {
            throw new IllegalStateException("The migration rollback copy is missing: " + database);
        }
        try {
            Files.copy(database, DatabaseEncryption.databaseFile(dataDirectory),
                    StandardCopyOption.REPLACE_EXISTING);
            Path marker = rollback.resolve(DatabaseEncryption.FILE_NAME);
            if (Files.isRegularFile(marker)) {
                Files.copy(marker, dataDirectory.resolve(DatabaseEncryption.FILE_NAME),
                        StandardCopyOption.REPLACE_EXISTING);
            } else {
                DatabaseEncryption.delete(dataDirectory);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Could not restore the migration rollback copy: "
                    + error.getMessage(), error);
        }
    }

    /** Copies every current database file and the marker into the rollback directory. */
    static void captureRollback(Path dataDirectory) {
        Path rollback = rollbackDirectory(dataDirectory);
        try {
            Files.createDirectories(rollback);
            List<Path> files = databaseFiles(dataDirectory);
            for (int index = 0; index < files.size(); index++) {
                Path file = files.get(index);
                Files.copy(file, rollback.resolve(file.getFileName().toString()),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            Path marker = dataDirectory.resolve(DatabaseEncryption.FILE_NAME);
            if (Files.isRegularFile(marker)) {
                Files.copy(marker, rollback.resolve(DatabaseEncryption.FILE_NAME),
                        StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Could not create the migration rollback copy: "
                    + error.getMessage(), error);
        }
    }

    /** The H2 database file plus any sidecar files H2 keeps beside it. */
    static List<Path> databaseFiles(Path dataDirectory) {
        ArrayList<Path> files = new ArrayList<Path>();
        Path database = DatabaseEncryption.databaseFile(dataDirectory);
        if (Files.isRegularFile(database)) {
            files.add(database);
        }
        Path trace = dataDirectory.resolve(DATABASE_NAME + ".trace.db");
        if (Files.isRegularFile(trace)) {
            files.add(trace);
        }
        return files;
    }

    /** Moves the live database files aside so the staged files can take their place. */
    static void moveLiveToRollback(Path dataDirectory) {
        List<Path> files = databaseFiles(dataDirectory);
        Path rollback = rollbackDirectory(dataDirectory);
        try {
            Files.createDirectories(rollback);
            for (int index = 0; index < files.size(); index++) {
                Path file = files.get(index);
                Files.move(file, rollback.resolve(file.getFileName().toString()),
                        StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Could not move the live database aside: "
                    + error.getMessage(), error);
        }
    }

    /** Moves the verified staged database into the live data directory. */
    static void moveStagingIntoPlace(Path dataDirectory) {
        Path staging = stagingDirectory(dataDirectory);
        Path database = staging.resolve(DATABASE_NAME);
        if (!Files.isRegularFile(database)) {
            throw new IllegalStateException("The staged database is missing: " + database);
        }
        try {
            Files.move(database, DatabaseEncryption.databaseFile(dataDirectory),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            throw new IllegalStateException("Could not place the staged database: "
                    + error.getMessage(), error);
        }
    }

    static void deleteTree(java.io.File file) {
        if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
            java.io.File[] children = file.listFiles();
            if (children != null) {
                for (int index = 0; index < children.length; index++) {
                    deleteTree(children[index]);
                }
            }
        }
        file.delete();
    }

    private static String valueOf(List<String> lines, String name) {
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index).trim();
            if (line.startsWith(name + "=")) {
                return line.substring(name.length() + 1).trim();
            }
        }
        throw new IllegalStateException("The migration journal is missing " + name);
    }
}
