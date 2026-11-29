package com.tetherolide.plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Trust gating, integrity rejection, handshake and lifecycle through the registry. */
public class PluginRegistryTest {

    @Test
    public void onlyTrustedIntactPluginsAreRegisteredAndStarted() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-registry-");
        try {
            Path entrypoint = PluginTestSupport.write(directory, "entry.bin", "fixture");
            String hash = PluginIntegrity.sha256(entrypoint);
            PluginTestSupport.write(directory, "trusted.json",
                PluginTestSupport.manifestJson("trusted", true, PluginTestSupport.executable(),
                    "entry.bin", hash, "[\"tool:echo\"]", "[\"tool:echo\"]"));
            PluginTestSupport.write(directory, "untrusted.json",
                PluginTestSupport.manifestJson("untrusted", false,
                    "C:\\definitely\\missing\\plugin.exe", "entry.bin", hash, "[]", "[]"));

            PluginRegistry registry = new PluginRegistry(directory);
            registry.loadDirectory();
            Assertions.assertEquals(2, registry.getDescriptors().size());
            Assertions.assertTrue(registry.isRegistered("trusted"));
            Assertions.assertFalse(registry.isRegistered("untrusted"));
            Assertions.assertEquals(PluginDescriptor.Status.UNTRUSTED,
                registry.getDescriptor("untrusted").getStatus());

            try {
                registry.start("untrusted");
                Assertions.fail("an untrusted plugin must never start");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("untrusted"), error.getMessage());
            }
            Assertions.assertNull(registry.getProcess("untrusted"));

            PluginProcess process = registry.start("trusted");
            Assertions.assertNotNull(process);
            Assertions.assertTrue(process.isRunning());
            Assertions.assertEquals(process, registry.start("trusted"));
            Assertions.assertTrue(registry.stop("trusted"));
            Assertions.assertTrue(process.waitFor(5L));
            Assertions.assertEquals(0, process.getExitCode());
            Assertions.assertFalse(registry.stop("trusted"));
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void integrityMismatchDeniesStartWithoutExecuting() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-registry-");
        try {
            PluginTestSupport.write(directory, "entry.bin", "fixture");
            PluginTestSupport.write(directory, "tampered.json",
                PluginTestSupport.manifestJson("tampered", true, "C:\\missing\\plugin.exe",
                    "entry.bin", PluginTestSupport.zeroHash(), "[]", "[]"));
            PluginRegistry registry = new PluginRegistry(directory);
            registry.loadDirectory();
            Assertions.assertEquals(PluginDescriptor.Status.INTEGRITY_FAILED,
                registry.getDescriptor("tampered").getStatus());
            try {
                registry.start("tampered");
                Assertions.fail("a tampered plugin must never start");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("integrity"), error.getMessage());
            }
            Assertions.assertNull(registry.getProcess("tampered"));
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void entrypointOutsidePluginDirectoryIsRejected() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-registry-");
        try {
            PluginTestSupport.write(directory, "escape.json",
                PluginTestSupport.manifestJson("escape", true, PluginTestSupport.executable(),
                    "../outside.bin", PluginTestSupport.zeroHash(), "[]", "[]"));
            PluginRegistry registry = new PluginRegistry(directory);
            registry.loadDirectory();
            Assertions.assertEquals(PluginDescriptor.Status.INTEGRITY_FAILED,
                registry.getDescriptor("escape").getStatus());
            Assertions.assertTrue(registry.getDescriptor("escape").getReason().contains("escapes"),
                registry.getDescriptor("escape").getReason());
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }
}
