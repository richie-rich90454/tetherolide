package com.tetherolide.failure;

import com.tetherolide.storage.AttachmentStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Disk exhaustion simulation using a read-only attachment root. */
public class DiskFailureTest {

    @Test
    public void readOnlyRootReportsClearStorageErrorOrSkipsWhenPlatformAllowsWrites() throws Exception {
        Path directory = FailureFiles.newDirectory("tetherolide-failure-disk-");
        Path readOnly = directory.resolve("read-only");
        Files.createDirectories(readOnly);
        FailureFiles.writeFilled(readOnly.resolve("source.bin"), 4096);
        boolean posixApplied = false;
        try {
            Set<PosixFilePermission> readOnlyMode = EnumSet.of(
                PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE);
            try {
                Files.setPosixFilePermissions(readOnly, readOnlyMode);
                posixApplied = true;
            } catch (UnsupportedOperationException unsupported) {
                Assumptions.assumeTrue(false,
                    "POSIX permissions are unsupported; Windows ACLs still allow writes");
            }
            // A privileged process can write to a read-only directory; do not test that case.
            Path probe = null;
            try {
                probe = Files.createTempFile(readOnly, "probe-", ".tmp");
            } catch (IOException denied) {
                // Expected: the fixture is genuinely read-only.
            }
            if (probe != null) {
                Files.deleteIfExists(probe);
                Assumptions.assumeTrue(false,
                    "This platform or user can still write to a read-only directory");
            }

            IOException failure = Assertions.assertThrows(IOException.class,
                new StoreAttachment(new AttachmentStore(readOnly.resolve("attachments"), null),
                    readOnly.resolve("source.bin")));
            Assertions.assertTrue(failure.getMessage().contains("Could not create attachments directory"),
                failure.getMessage());
        } finally {
            if (posixApplied) {
                Files.setPosixFilePermissions(readOnly, EnumSet.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE));
            }
            FailureFiles.delete(directory);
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
}
