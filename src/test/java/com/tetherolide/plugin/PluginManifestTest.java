package com.tetherolide.plugin;

import java.io.IOException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Manifest parsing, required fields and protocol version validation. */
public class PluginManifestTest {

    @Test
    public void validManifestExposesAllDeclaredFields() throws Exception {
        String json = PluginTestSupport.manifestJson("fixture", true, "java", "plugin.bin",
            PluginTestSupport.zeroHash(), "[\"tool:echo\"]", "[\"tool:echo\"]");
        PluginManifest manifest = PluginManifest.parse(json);
        Assertions.assertEquals("fixture", manifest.getId());
        Assertions.assertEquals("Fixture Plugin", manifest.getName());
        Assertions.assertEquals("1.0.0", manifest.getVersion());
        Assertions.assertEquals("1", manifest.getProtocolVersion());
        Assertions.assertEquals("java", manifest.getExecutable());
        Assertions.assertEquals("plugin.bin", manifest.getEntrypoint());
        Assertions.assertEquals("Tetherolide Tests", manifest.getPublisher());
        Assertions.assertEquals("GPL-3.0-only", manifest.getLicense());
        Assertions.assertEquals(1, manifest.getCapabilities().size());
        Assertions.assertEquals("tool:echo", manifest.getCapabilities().get(0));
        Assertions.assertEquals("tool:echo", manifest.getPermissions().get(0));
        Assertions.assertEquals(0, manifest.getDependencies().size());
        Assertions.assertEquals(3, manifest.getArguments().size());
        Assertions.assertTrue(manifest.isTrusted());
    }

    @Test
    public void missingRequiredFieldIsRejected() throws Exception {
        String json = PluginTestSupport.manifestJson("fixture", true, "java", "plugin.bin",
            PluginTestSupport.zeroHash(), "[]", "[]");
        String broken = json.replace("\"name\":\"Fixture Plugin\",", "");
        try {
            PluginManifest.parse(broken);
            Assertions.fail("a manifest without a name must be rejected");
        } catch (IOException error) {
            Assertions.assertTrue(error.getMessage().contains("name"), error.getMessage());
        }
    }

    @Test
    public void unknownProtocolVersionIsRejected() throws Exception {
        String json = PluginTestSupport.manifestJson("fixture", true, "java", "plugin.bin",
            PluginTestSupport.zeroHash(), "[]", "[]");
        String broken = json.replace("\"protocolVersion\":\"1\"", "\"protocolVersion\":\"2\"");
        try {
            PluginManifest.parse(broken);
            Assertions.fail("an unknown protocol version must be rejected");
        } catch (IOException error) {
            Assertions.assertTrue(error.getMessage().contains("Unsupported plugin protocol version"),
                error.getMessage());
        }
    }

    @Test
    public void malformedJsonIsRejected() {
        try {
            PluginManifest.parse("{not json");
            Assertions.fail("malformed JSON must be rejected");
        } catch (IOException error) {
            Assertions.assertTrue(error.getMessage().length() > 0);
        }
    }

    @Test
    public void invalidIntegrityDigestIsRejected() throws Exception {
        String json = PluginTestSupport.manifestJson("fixture", true, "java", "plugin.bin",
            "abc", "[]", "[]");
        try {
            PluginManifest.parse(json);
            Assertions.fail("a non SHA-256 integrity value must be rejected");
        } catch (IOException error) {
            Assertions.assertTrue(error.getMessage().contains("SHA-256"), error.getMessage());
        }
    }

    @Test
    public void trustDefaultsToFalse() throws Exception {
        String json = PluginTestSupport.manifestJson("fixture", true, "java", "plugin.bin",
            PluginTestSupport.zeroHash(), "[]", "[]");
        String withoutTrust = json.replace(",\"trusted\":true", "");
        Assertions.assertFalse(PluginManifest.parse(withoutTrust).isTrusted());
    }
}
