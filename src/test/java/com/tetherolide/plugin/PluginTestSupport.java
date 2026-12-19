package com.tetherolide.plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Base64;

/** Shared fixture paths, manifest text and cleanup for plugin tests. */
final class PluginTestSupport {

    private static final KeyPair TEST_KEY = generateTestKey();

    private PluginTestSupport() {
    }

    private static KeyPair generateTestKey() {
        try {
            return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        } catch (GeneralSecurityException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    static KeyPair testKey() {
        return TEST_KEY;
    }

    static String publicKeyBase64() {
        return Base64.getEncoder().encodeToString(TEST_KEY.getPublic().getEncoded());
    }

    static String publicKeyPem() {
        return "-----BEGIN PUBLIC KEY-----\n" + publicKeyBase64()
            + "\n-----END PUBLIC KEY-----\n";
    }

    /** Appends a valid Ed25519 signature over the manifest's canonical bytes. */
    static String signed(String json) throws IOException {
        PluginManifest manifest = PluginManifest.parse(json);
        byte[] signature = sign(manifest);
        String keyId = PluginSignature.keyId(TEST_KEY.getPublic());
        return json.substring(0, json.length() - 1)
            + ",\"signature\":{\"algorithm\":\"ed25519\",\"keyId\":" + PluginJson.quote(keyId)
            + ",\"value\":" + PluginJson.quote(Base64.getEncoder().encodeToString(signature))
            + "}}";
    }

    static byte[] sign(PluginManifest manifest) throws IOException {
        try {
            Signature signer = Signature.getInstance("Ed25519");
            signer.initSign(TEST_KEY.getPrivate());
            signer.update(manifest.canonicalBytes());
            return signer.sign();
        } catch (GeneralSecurityException error) {
            throw new IOException("Could not sign fixture manifest", error);
        }
    }

    /** Registry backed by a trust store that contains the fixture publisher key. */
    static PluginRegistry registry(Path directory) throws IOException {
        return new PluginRegistry(directory, trustStore(directory), false);
    }

    /** Registry that also accepts unsigned plugins, for explicit opt-in tests. */
    static PluginRegistry unsignedRegistry(Path directory) throws IOException {
        return new PluginRegistry(directory, trustStore(directory), true);
    }

    static PluginTrustStore trustStore(Path directory) throws IOException {
        PluginTrustStore store = new PluginTrustStore(
            directory.resolve("trust").resolve("plugin-trust.json"));
        store.load();
        String keyId = PluginSignature.keyId(TEST_KEY.getPublic());
        if (!store.contains(keyId)) {
            store.importKey(publicKeyBase64());
        }
        return store;
    }

    static String executable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }

    static ArrayList<String> arguments() {
        ArrayList<String> values = new ArrayList<String>();
        values.add("-cp");
        values.add(System.getProperty("java.class.path"));
        values.add("com.tetherolide.plugin.TestPluginProcess");
        return values;
    }

    static Path write(Path directory, String name, String text) throws IOException {
        Path file = directory.resolve(name);
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    /** Writes a runnable launcher inside the plugin directory for integrity-checked starts. */
    static Path writeLauncher(Path directory) throws IOException {
        String java = executable();
        String classpath = System.getProperty("java.class.path");
        Path file;
        String script;
        if (File.separatorChar == '\\') {
            file = directory.resolve("plugin-launcher.cmd");
            script = "@echo off\r\n\"" + java + "\" -cp \"" + classpath + "\" "
                + "com.tetherolide.plugin.TestPluginProcess\r\n";
        } else {
            file = directory.resolve("plugin-launcher.sh");
            script = "#!/bin/sh\nexec \"" + java + "\" -cp \"" + classpath + "\" "
                + "com.tetherolide.plugin.TestPluginProcess \"$@\"\n";
        }
        Files.write(file, script.getBytes(StandardCharsets.UTF_8));
        file.toFile().setExecutable(true);
        return file;
    }

    static String manifestJson(String id, boolean trusted, String executable,
            String entrypoint, String integrity, String capabilitiesJson,
            String permissionsJson) throws IOException {
        StringBuilder argumentText = new StringBuilder();
        ArrayList<String> arguments = arguments();
        for (int index = 0; index < arguments.size(); index++) {
            if (index > 0) {
                argumentText.append(',');
            }
            argumentText.append(PluginJson.quote(arguments.get(index)));
        }
        return "{\"id\":" + PluginJson.quote(id) + ",\"name\":\"Fixture Plugin\","
            + "\"version\":\"1.0.0\",\"protocolVersion\":\"1\","
            + "\"capabilities\":" + capabilitiesJson + ","
            + "\"permissions\":" + permissionsJson + ","
            + "\"executable\":" + PluginJson.quote(executable) + ","
            + "\"entrypoint\":" + PluginJson.quote(entrypoint) + ","
            + "\"arguments\":[" + argumentText.toString() + "],"
            + "\"dependencies\":[],\"publisher\":\"Tetherolide Tests\","
            + "\"license\":\"GPL-3.0-only\",\"integrity\":" + PluginJson.quote(integrity)
            + ",\"trusted\":" + trusted + "}";
    }

    static String zeroHash() {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < 64; index++) {
            builder.append('0');
        }
        return builder.toString();
    }

    static void deleteTree(Path root) throws IOException {
        if (root == null || !Files.exists(root)) {
            return;
        }
        Files.walkFileTree(root, new DeleteVisitor());
    }

    private static final class DeleteVisitor extends SimpleFileVisitor<Path> {

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                throws IOException {
            Files.delete(file);
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path directory, IOException error)
                throws IOException {
            Files.delete(directory);
            return FileVisitResult.CONTINUE;
        }
    }
}
