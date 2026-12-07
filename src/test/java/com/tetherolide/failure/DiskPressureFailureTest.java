package com.tetherolide.failure;

import com.tetherolide.storage.AttachmentStore;
import com.tetherolide.storage.BackupService;
import com.tetherolide.storage.Database;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;

/**
 * Disk-space pressure: writes that cannot reach disk must fail with a clear error and
 * leave no partial row behind. A real unwritable directory is only available on POSIX
 * platforms, so those cases skip cleanly (JUnit assumption) where ACLs still allow writes.
 */
@Timeout(120)
public class DiskPressureFailureTest {

    private static final int SOURCE_BYTES = 4096;

    @Test
    public void attachmentRootThatIsARegularFileFailsBeforeWritingAnything() throws Exception {
        Path directory = FailureFiles.newDirectory("tetherolide-disk-attach-");
        try {
            Path blocked = directory.resolve("attachments-as-file");
            Files.write(blocked, "keep".getBytes(StandardCharsets.UTF_8));
            Path source = directory.resolve("source.bin");
            FailureFiles.writeFilled(source, SOURCE_BYTES);
            AttachmentStore store = new AttachmentStore(blocked, null);

            IOException failure = Assertions.assertThrows(IOException.class,
                new StoreAttachment(store, source));
            Assertions.assertTrue(failure.getMessage().contains(
                "Could not create attachments directory"), failure.getMessage());
            Assertions.assertEquals("keep",
                new String(Files.readAllBytes(blocked), StandardCharsets.UTF_8));
            Assertions.assertEquals(2, childCount(directory),
                "Only the blocking file and the source may exist");
        } finally {
            FailureFiles.delete(directory);
        }
    }

    @Test
    public void failedAttachmentRowRollsBackAndLeavesNoPartialFile() throws Exception {
        Path directory = FailureFiles.newDirectory("tetherolide-disk-row-");
        Database database = null;
        try {
            database = new Database(directory.resolve("data"));
            database.migrate();
            Path root = directory.resolve("attachments");
            Path source = directory.resolve("payload.bin");
            FailureFiles.writeFilled(source, SOURCE_BYTES);
            AttachmentStore store = new AttachmentStore(root, database);
            // The lookup still works but every new row is rejected, like a full disk mid-insert.
            execute(database, "ALTER TABLE attachments ADD CONSTRAINT disk_pressure_probe "
                + "CHECK (size_bytes < 0)");

            IOException failure = Assertions.assertThrows(IOException.class,
                new StoreAttachment(store, source));
            Assertions.assertTrue(failure.getMessage().contains(
                "Could not record attachment metadata"), failure.getMessage());
            Assertions.assertEquals(0, count(database, "SELECT COUNT(*) FROM attachments"));

            // Whatever reached the store is a complete file, never a truncated partial one.
            ArrayList<File> files = collectFiles(root.toFile());
            for (int index = 0; index < files.size(); index++) {
                Assertions.assertEquals(SOURCE_BYTES, files.get(index).length(),
                    "Partial file left behind: " + files.get(index));
            }
            store.deleteUnreferenced();
            Assertions.assertEquals(0, collectFiles(root.toFile()).size(),
                "Orphaned files must be garbage collected");
        } finally {
            if (database != null) {
                database.close();
            }
            FailureFiles.delete(directory);
        }
    }

    @Test
    public void backupIntoARegularFileFailsClearlyWithoutAValidBackup() throws Exception {
        Path directory = FailureFiles.newDirectory("tetherolide-disk-backup-");
        Database database = null;
        try {
            database = new Database(directory.resolve("data"));
            database.migrate();
            Path blocked = directory.resolve("backups-as-file");
            Files.write(blocked, "keep".getBytes(StandardCharsets.UTF_8));
            BackupService service = new BackupService(database, directory.resolve("attachments"));

            IllegalStateException failure = Assertions.assertThrows(IllegalStateException.class,
                new RunBackup(service, blocked));
            Assertions.assertTrue(failure.getMessage().contains("Backup failed"),
                failure.getMessage());
            Assertions.assertEquals(0, service.recover(blocked));
            Assertions.assertEquals(2, childCount(directory),
                "Only the data directory and the blocking file may exist");
        } finally {
            if (database != null) {
                database.close();
            }
            FailureFiles.delete(directory);
        }
    }

    @Test
    public void readOnlyAttachmentRootRejectsWritesOrSkips() throws Exception {
        Path directory = FailureFiles.newDirectory("tetherolide-disk-readonly-");
        Path readOnly = directory.resolve("read-only");
        Files.createDirectories(readOnly);
        FailureFiles.writeFilled(readOnly.resolve("source.bin"), SOURCE_BYTES);
        boolean posixApplied = false;
        try {
            posixApplied = makeReadOnly(readOnly);
            if (!posixApplied) {
                Assumptions.assumeTrue(false,
                    "POSIX permissions are unsupported; Windows ACLs still allow writes");
            }
            if (canWrite(readOnly)) {
                Assumptions.assumeTrue(false,
                    "This platform or user can still write to a read-only directory");
            }
            AttachmentStore store = new AttachmentStore(readOnly.resolve("attachments"), null);
            IOException failure = Assertions.assertThrows(IOException.class,
                new StoreAttachment(store, readOnly.resolve("source.bin")));
            Assertions.assertTrue(failure.getMessage().contains(
                "Could not create attachments directory"), failure.getMessage());
            Assertions.assertEquals(1, childCount(readOnly),
                "The failed store must not create files inside the read-only root");
        } finally {
            if (posixApplied) {
                restoreWritable(readOnly);
            }
            FailureFiles.delete(directory);
        }
    }

    @Test
    public void readOnlyBackupDestinationFailsClearlyOrSkips() throws Exception {
        Path directory = FailureFiles.newDirectory("tetherolide-disk-backup-ro-");
        Path readOnly = directory.resolve("destination");
        Files.createDirectories(readOnly);
        Database database = null;
        boolean posixApplied = false;
        try {
            database = new Database(directory.resolve("data"));
            database.migrate();
            posixApplied = makeReadOnly(readOnly);
            if (!posixApplied) {
                Assumptions.assumeTrue(false,
                    "POSIX permissions are unsupported; Windows ACLs still allow writes");
            }
            if (canWrite(readOnly)) {
                Assumptions.assumeTrue(false,
                    "This platform or user can still write to a read-only directory");
            }
            BackupService service = new BackupService(database, directory.resolve("attachments"));
            IllegalStateException failure = Assertions.assertThrows(IllegalStateException.class,
                new RunBackup(service, readOnly));
            Assertions.assertTrue(failure.getMessage().contains("Backup failed"),
                failure.getMessage());
            Assertions.assertEquals(0, childCount(readOnly),
                "A failed backup must not leave a partial backup directory");
        } finally {
            if (posixApplied) {
                restoreWritable(readOnly);
            }
            if (database != null) {
                database.close();
            }
            FailureFiles.delete(directory);
        }
    }

    private static boolean makeReadOnly(Path directory) {
        try {
            Set<PosixFilePermission> readOnlyMode = EnumSet.of(
                PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE);
            Files.setPosixFilePermissions(directory, readOnlyMode);
            return true;
        } catch (UnsupportedOperationException unsupported) {
            return false;
        } catch (IOException error) {
            return false;
        }
    }

    private static void restoreWritable(Path directory) {
        try {
            Files.setPosixFilePermissions(directory, EnumSet.of(
                PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE));
        } catch (IOException ignored) {
            // Cleanup must not hide the failure under test.
        }
    }

    /** Probes with a real temp file because a privileged user may ignore the mode bits. */
    private static boolean canWrite(Path directory) {
        Path probe = null;
        try {
            probe = Files.createTempFile(directory, "probe-", ".tmp");
            return true;
        } catch (IOException denied) {
            return false;
        } finally {
            if (probe != null) {
                try {
                    Files.deleteIfExists(probe);
                } catch (IOException ignored) {
                    // The probe only proves writability; its cleanup is best effort.
                }
            }
        }
    }

    private static int childCount(Path directory) {
        String[] children = directory.toFile().list();
        return children == null ? 0 : children.length;
    }

    private static ArrayList<File> collectFiles(File directory) {
        ArrayList<File> files = new ArrayList<File>();
        File[] entries = directory.listFiles();
        if (entries == null) {
            return files;
        }
        for (int index = 0; index < entries.length; index++) {
            if (entries[index].isDirectory()) {
                files.addAll(collectFiles(entries[index]));
            } else {
                files.add(entries[index]);
            }
        }
        return files;
    }

    private static void execute(Database database, String sql) throws SQLException {
        Connection connection = database.connection();
        try {
            Statement statement = connection.createStatement();
            try {
                statement.execute(sql);
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private static int count(Database database, String sql) throws SQLException {
        Connection connection = database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(sql);
            try {
                ResultSet result = statement.executeQuery();
                return result.next() ? result.getInt(1) : -1;
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private static final class StoreAttachment implements Executable {

        private final AttachmentStore store;
        private final Path source;

        StoreAttachment(AttachmentStore value, Path input) {
            this.store = value;
            this.source = input;
        }

        public void execute() throws IOException {
            this.store.store(this.source, "source.bin", "application/octet-stream");
        }
    }

    private static final class RunBackup implements Executable {

        private final BackupService service;
        private final Path destination;

        RunBackup(BackupService value, Path target) {
            this.service = value;
            this.destination = target;
        }

        public void execute() {
            this.service.backup(this.destination);
        }
    }
}
