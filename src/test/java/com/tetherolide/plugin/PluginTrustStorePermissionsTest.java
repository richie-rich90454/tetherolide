package com.tetherolide.plugin;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Owner-only trust store permissions and the verify-after-write check. */
public final class PluginTrustStorePermissionsTest {

    private static boolean posix() {
        return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
    }

    private static final Set<PosixFilePermission> FILE_MODE =
        PosixFilePermissions.fromString("rw-------");

    @Test
    public void savedStoreAndDirectoryAreOwnerOnlyOnPosix() throws Exception {
        Assumptions.assumeTrue(posix(), "POSIX file permissions are not supported");
        Path directory = Files.createTempDirectory("tetherolide-trust-perms-");
        try {
            PluginTrustStore store = new PluginTrustStore(directory.resolve("plugin-trust.json"));
            store.load();
            store.importKey(PluginTestSupport.publicKeyBase64());

            Assertions.assertEquals(FILE_MODE, Files.getPosixFilePermissions(store.getFile()));
            Assertions.assertEquals(PosixFilePermissions.fromString("rwx------"),
                Files.getPosixFilePermissions(directory));
            Assertions.assertTrue(PluginTrustStore.isOwnerOnly(store.getFile()));
            Assertions.assertNull(store.getPermissionWarning());
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void verifyAfterWriteDetectsLoosePermissionsOnPosix() throws Exception {
        Assumptions.assumeTrue(posix(), "POSIX file permissions are not supported");
        Path file = Files.createTempFile("tetherolide-trust-mode-", ".json");
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
            Assertions.assertFalse(PluginTrustStore.isOwnerOnly(file));

            Assertions.assertNull(PluginTrustStore.enforceOwnerOnly(file, FILE_MODE));

            Assertions.assertEquals(FILE_MODE, Files.getPosixFilePermissions(file));
            Assertions.assertTrue(PluginTrustStore.isOwnerOnly(file));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void missingPathFailsClosedOnPosix() throws Exception {
        Assumptions.assumeTrue(posix(), "POSIX file permissions are not supported");
        Path directory = Files.createTempDirectory("tetherolide-trust-missing-");
        try {
            try {
                PluginTrustStore.enforceOwnerOnly(directory.resolve("missing.json"), FILE_MODE);
                Assertions.fail("enforcing permissions on a missing file must fail");
            } catch (IOException expected) {
                Assertions.assertTrue(expected.getMessage().contains("Cannot enforce"),
                    expected.getMessage());
            }
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void windowsSaveReportsInheritedAclOwner() throws Exception {
        Assumptions.assumeFalse(posix(), "POSIX mode is covered by the POSIX tests");
        Path directory = Files.createTempDirectory("tetherolide-trust-acl-");
        try {
            PluginTrustStore store = new PluginTrustStore(directory.resolve("plugin-trust.json"));
            store.load();
            store.importKey(PluginTestSupport.publicKeyBase64());

            String warning = store.getPermissionWarning();
            Assertions.assertNotNull(warning);
            Assertions.assertTrue(warning.contains("owner"), warning);
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }
}
