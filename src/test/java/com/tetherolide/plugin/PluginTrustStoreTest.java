package com.tetherolide.plugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Trust store persistence, bounds and fail-closed parsing. */
public final class PluginTrustStoreTest {

    @Test
    public void importPersistsPemAndReloadsTheSameFingerprint() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-");
        try {
            PluginTrustStore store = new PluginTrustStore(directory.resolve("plugin-trust.json"));
            store.load();
            PluginTrustStore.TrustedKey key = store.importKey(PluginTestSupport.publicKeyPem());
            Assertions.assertEquals(PluginSignature.keyId(PluginTestSupport.testKey().getPublic()),
                key.getKeyId());

            PluginTrustStore reloaded = new PluginTrustStore(
                directory.resolve("plugin-trust.json"));
            reloaded.load();
            Assertions.assertEquals(1, reloaded.keys().size());
            Assertions.assertNotNull(reloaded.publicKey(key.getKeyId()));
            Assertions.assertNull(reloaded.publicKey("0000000000000000"));
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void duplicateImportIsRejected() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-");
        try {
            PluginTrustStore store = new PluginTrustStore(directory.resolve("plugin-trust.json"));
            store.load();
            store.importKey(PluginTestSupport.publicKeyBase64());
            try {
                store.importKey(PluginTestSupport.publicKeyPem());
                Assertions.fail("importing the same key twice must be rejected");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("already trusted"),
                    error.getMessage());
            }
            Assertions.assertEquals(1, store.keys().size());
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void removePersistsAcrossReload() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-");
        try {
            Path file = directory.resolve("plugin-trust.json");
            PluginTrustStore store = new PluginTrustStore(file);
            store.load();
            String keyId = store.importKey(PluginTestSupport.publicKeyBase64()).getKeyId();
            Assertions.assertTrue(store.remove(keyId));
            Assertions.assertFalse(store.remove(keyId));

            PluginTrustStore reloaded = new PluginTrustStore(file);
            reloaded.load();
            Assertions.assertEquals(0, reloaded.keys().size());
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void malformedFileFailsClosed() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-");
        try {
            Path file = directory.resolve("plugin-trust.json");
            Files.write(file, "{not json".getBytes(StandardCharsets.UTF_8));
            PluginTrustStore store = new PluginTrustStore(file);
            try {
                store.load();
                Assertions.fail("malformed trust store must be rejected");
            } catch (IOException expected) {
                Assertions.assertTrue(store.keys().isEmpty());
            }
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void oversizedFileIsRejected() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-");
        try {
            Path file = directory.resolve("plugin-trust.json");
            byte[] oversized = new byte[(1024 * 1024) + 1];
            for (int index = 0; index < oversized.length; index++) {
                oversized[index] = ' ';
            }
            Files.write(file, oversized);
            PluginTrustStore store = new PluginTrustStore(file);
            try {
                store.load();
                Assertions.fail("an oversized trust store must be rejected");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("size"), error.getMessage());
            }
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void storedKeyIdMustMatchTheRecomputedFingerprint() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-");
        try {
            Path file = directory.resolve("plugin-trust.json");
            String wrong = PluginTestSupport.zeroHash();
            Files.write(file, ("{\"version\":1,\"keys\":[{\"algorithm\":\"ed25519\","
                + "\"keyId\":" + PluginJson.quote(wrong) + ",\"publicKey\":"
                + PluginJson.quote(PluginTestSupport.publicKeyBase64()) + "}]}")
                .getBytes(StandardCharsets.UTF_8));
            PluginTrustStore store = new PluginTrustStore(file);
            try {
                store.load();
                Assertions.fail("a mismatched stored keyId must be rejected");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("keyId"), error.getMessage());
            }
            Assertions.assertTrue(store.keys().isEmpty());
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void duplicateKeyIdsInOneFileAreRejected() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-");
        try {
            Path file = directory.resolve("plugin-trust.json");
            String keyId = PluginSignature.keyId(PluginTestSupport.testKey().getPublic());
            String entry = "{\"algorithm\":\"ed25519\",\"keyId\":" + PluginJson.quote(keyId)
                + ",\"publicKey\":" + PluginJson.quote(PluginTestSupport.publicKeyBase64()) + "}";
            Files.write(file, ("{\"version\":1,\"keys\":[" + entry + "," + entry + "]}")
                .getBytes(StandardCharsets.UTF_8));
            PluginTrustStore store = new PluginTrustStore(file);
            try {
                store.load();
                Assertions.fail("duplicate keyIds must be rejected");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("Duplicate"), error.getMessage());
            }
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void keyCountIsBoundedAtSixtyFour() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-");
        try {
            PluginTrustStore store = new PluginTrustStore(directory.resolve("plugin-trust.json"));
            store.load();
            KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
            for (int index = 0; index < 64; index++) {
                PublicKey key = generator.generateKeyPair().getPublic();
                store.importKey(Base64.getEncoder().encodeToString(key.getEncoded()));
            }
            Assertions.assertEquals(64, store.keys().size());
            PublicKey extra = generator.generateKeyPair().getPublic();
            try {
                store.importKey(Base64.getEncoder().encodeToString(extra.getEncoded()));
                Assertions.fail("the 65th key must be rejected");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("maximum"), error.getMessage());
            }
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void saveLeavesNoTemporaryFilesBehind() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-trust-");
        try {
            PluginTrustStore store = new PluginTrustStore(directory.resolve("plugin-trust.json"));
            store.load();
            store.importKey(PluginTestSupport.publicKeyBase64());
            List<Path> files = new java.util.ArrayList<Path>();
            java.nio.file.DirectoryStream<Path> stream = Files.newDirectoryStream(directory);
            try {
                for (Path entry : stream) {
                    files.add(entry.getFileName());
                }
            } finally {
                stream.close();
            }
            Assertions.assertEquals(1, files.size());
            Assertions.assertEquals("plugin-trust.json", files.get(0).toString());
        } finally {
            PluginTestSupport.deleteTree(directory);
        }
    }
}
