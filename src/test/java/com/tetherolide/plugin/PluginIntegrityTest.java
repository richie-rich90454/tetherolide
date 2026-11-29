package com.tetherolide.plugin;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** SHA-256 entrypoint verification with streaming file reads. */
public class PluginIntegrityTest {

    @Test
    public void computesKnownDigestAndAcceptsUppercase() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-hash-");
        try {
            Path file = PluginTestSupport.write(directory, "entry.bin", "abc");
            String expected = "ba7816bf8f01cfea414140de5dae2223"
                + "b00361a396177a9cb410ff61f20015ad";
            Assertions.assertEquals(expected, PluginIntegrity.sha256(file));
            Assertions.assertTrue(PluginIntegrity.matches(file, expected.toUpperCase()));
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void detectsMismatchAndRejectsInvalidHex() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-hash-");
        try {
            Path file = PluginTestSupport.write(directory, "entry.bin", "abc");
            Assertions.assertFalse(PluginIntegrity.matches(file, PluginTestSupport.zeroHash()));
            Assertions.assertFalse(PluginIntegrity.matches(file, "not-a-digest"));
            Assertions.assertFalse(PluginIntegrity.isSha256Hex("abc"));
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }
}
