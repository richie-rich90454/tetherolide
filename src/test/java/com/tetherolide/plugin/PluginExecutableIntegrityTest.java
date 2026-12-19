package com.tetherolide.plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The launched executable, not only the declared entrypoint, must be contained and verified. */
public final class PluginExecutableIntegrityTest {

    @Test
    public void executableOutsidePluginDirectoryIsRejectedBeforeStart() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-exec-escape-");
        PluginRegistry registry = null;
        try {
            Path outside = directory.getParent().resolve("outside-" + System.nanoTime() + ".bin");
            Files.write(outside, "outside payload".getBytes("UTF-8"));
            Path entrypoint = PluginTestSupport.write(directory, "entry.bin", "fixture");
            String hash = PluginIntegrity.sha256(entrypoint);
            PluginTestSupport.write(directory, "plugin.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("escape", true,
                    outside.toString(), "entry.bin", hash, "[]", "[]")));
            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            try {
                registry.start("escape");
                Assertions.fail("an executable outside the plugin directory must not start");
            } catch (IOException expected) {
                Assertions.assertTrue(expected.getMessage().contains("escapes"),
                    expected.getMessage());
            }
            Assertions.assertNull(registry.getProcess("escape"));
            Files.deleteIfExists(outside);
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void executableHashMismatchIsRejectedBeforeStart() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-exec-hash-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.write(directory, "entry.bin", "fixture");
            String hash = PluginIntegrity.sha256(entrypoint);
            PluginTestSupport.write(directory, "runner.bin", "different payload");
            PluginTestSupport.write(directory, "plugin.json",
                PluginTestSupport.signed(PluginTestSupport.manifestJson("mismatch", true,
                    "runner.bin", "entry.bin", hash, "[]", "[]")));
            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            try {
                registry.start("mismatch");
                Assertions.fail("an executable whose hash differs from the manifest must not start");
            } catch (IOException expected) {
                Assertions.assertTrue(expected.getMessage().contains("hash does not match"),
                    expected.getMessage());
            }
            Assertions.assertNull(registry.getProcess("mismatch"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }
}
