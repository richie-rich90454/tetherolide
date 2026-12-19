package com.tetherolide.plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The registry runs only signature-verified plugins, or unsigned ones on opt-in. */
public final class PluginRegistryTrustTest {

    @Test
    public void signedPluginWithTrustedKeyStarts() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-registry-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            PluginTestSupport.write(directory, "trusted.json",
                trustedManifest(entrypoint, PluginIntegrity.sha256(entrypoint)));
            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();

            PluginDescriptor descriptor = registry.getDescriptor("trusted");
            Assertions.assertEquals(PluginDescriptor.Status.REGISTERED, descriptor.getStatus());
            Assertions.assertEquals(PluginTrustStatus.SIGNED_TRUSTED,
                descriptor.getTrustStatus());
            Assertions.assertEquals("", descriptor.getTrustWarning());
            PluginProcess process = registry.start("trusted");
            Assertions.assertTrue(process.isRunning());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void signedPluginWithUnknownKeyNeverStarts() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-unknown-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            PluginTestSupport.write(directory, "trusted.json",
                trustedManifest(entrypoint, PluginIntegrity.sha256(entrypoint)));
            registry = new PluginRegistry(directory,
                new PluginTrustStore(directory.resolve("empty-trust.json")), false);
            registry.loadDirectory();

            PluginDescriptor descriptor = registry.getDescriptor("trusted");
            Assertions.assertEquals(PluginDescriptor.Status.UNTRUSTED, descriptor.getStatus());
            Assertions.assertEquals(PluginTrustStatus.SIGNED_UNKNOWN_KEY,
                descriptor.getTrustStatus());
            Assertions.assertTrue(descriptor.getReason().contains("unknown key"),
                descriptor.getReason());
            try {
                registry.start("trusted");
                Assertions.fail("a plugin signed by an unknown key must never start");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("untrusted"),
                    error.getMessage());
            }
            Assertions.assertNull(registry.getProcess("trusted"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void invalidSignatureNeverStarts() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-invalid-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            String signed = trustedManifest(entrypoint, PluginIntegrity.sha256(entrypoint));
            String tampered = signed.replace("\"version\":\"1.0.0\"", "\"version\":\"9.9.9\"");
            PluginTestSupport.write(directory, "trusted.json", tampered);
            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();

            PluginDescriptor descriptor = registry.getDescriptor("trusted");
            Assertions.assertEquals(PluginDescriptor.Status.UNTRUSTED, descriptor.getStatus());
            Assertions.assertEquals(PluginTrustStatus.INVALID_SIGNATURE,
                descriptor.getTrustStatus());
            Assertions.assertTrue(descriptor.getReason().contains("invalid"),
                descriptor.getReason());
            try {
                registry.start("trusted");
                Assertions.fail("a plugin with an invalid signature must never start");
            } catch (IOException expected) {
                Assertions.assertTrue(expected.getMessage().contains("untrusted"),
                    expected.getMessage());
            }
            Assertions.assertNull(registry.getProcess("trusted"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void unsignedPluginIsUntrustedByDefault() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-unsigned-");
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            PluginTestSupport.write(directory, "plain.json",
                PluginTestSupport.manifestJson("plain", true,
                    entrypoint.toAbsolutePath().toString(),
                    entrypoint.getFileName().toString(),
                    PluginIntegrity.sha256(entrypoint), "[]", "[]"));
            PluginRegistry registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();

            PluginDescriptor descriptor = registry.getDescriptor("plain");
            Assertions.assertEquals(PluginDescriptor.Status.UNTRUSTED, descriptor.getStatus());
            Assertions.assertEquals(PluginTrustStatus.UNSIGNED, descriptor.getTrustStatus());
            Assertions.assertTrue(descriptor.getReason().contains("unsigned"),
                descriptor.getReason());
            Assertions.assertFalse(descriptor.isRunnable());
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void unsignedPluginRunsOnlyWithExplicitSettingAndWarning() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-allow-");
        PluginRegistry registry = null;
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            PluginTestSupport.write(directory, "plain.json",
                PluginTestSupport.manifestJson("plain", true,
                    entrypoint.toAbsolutePath().toString(),
                    entrypoint.getFileName().toString(),
                    PluginIntegrity.sha256(entrypoint),
                    "[\"tool:echo\"]", "[\"tool:echo\"]"));
            registry = PluginTestSupport.unsignedRegistry(directory);
            registry.loadDirectory();

            PluginDescriptor descriptor = registry.getDescriptor("plain");
            Assertions.assertEquals(PluginDescriptor.Status.REGISTERED, descriptor.getStatus());
            Assertions.assertEquals(PluginTrustStatus.UNSIGNED, descriptor.getTrustStatus());
            Assertions.assertTrue(descriptor.getTrustWarning().contains("allowUnsigned"),
                descriptor.getTrustWarning());
            Assertions.assertTrue(descriptor.isRunnable());
            Assertions.assertTrue(registry.start("plain").isRunning());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void tamperedEntrypointStillFailsTheHashAfterTrust() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-hash-");
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            PluginTestSupport.write(directory, "trusted.json",
                trustedManifest(entrypoint, PluginTestSupport.zeroHash()));
            PluginRegistry registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();

            PluginDescriptor descriptor = registry.getDescriptor("trusted");
            Assertions.assertEquals(PluginTrustStatus.SIGNED_TRUSTED,
                descriptor.getTrustStatus());
            Assertions.assertEquals(PluginDescriptor.Status.INTEGRITY_FAILED,
                descriptor.getStatus());
            Assertions.assertFalse(descriptor.isRunnable());
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void removingTheKeyRevokesTrustAfterReload() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-revoke-");
        try {
            Path entrypoint = PluginTestSupport.writeLauncher(directory);
            PluginTestSupport.write(directory, "trusted.json",
                trustedManifest(entrypoint, PluginIntegrity.sha256(entrypoint)));
            PluginTrustStore store = PluginTestSupport.trustStore(directory);
            PluginRegistry registry = new PluginRegistry(directory, store, false);
            registry.loadDirectory();
            Assertions.assertEquals(PluginDescriptor.Status.REGISTERED,
                registry.getDescriptor("trusted").getStatus());

            Assertions.assertTrue(store.remove(
                PluginSignature.keyId(PluginTestSupport.testKey().getPublic())));
            registry.loadDirectory();
            PluginDescriptor descriptor = registry.getDescriptor("trusted");
            Assertions.assertEquals(PluginDescriptor.Status.UNTRUSTED, descriptor.getStatus());
            Assertions.assertEquals(PluginTrustStatus.SIGNED_UNKNOWN_KEY,
                descriptor.getTrustStatus());
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    private static String trustedManifest(Path entrypoint, String integrity)
            throws IOException {
        return PluginTestSupport.signed(PluginTestSupport.manifestJson("trusted", true,
            entrypoint.toAbsolutePath().toString(), entrypoint.getFileName().toString(),
            integrity, "[\"tool:echo\"]", "[\"tool:echo\"]"));
    }
}
