package com.tetherolide.plugin;

import com.tetherolide.tool.ToolResult;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Native tool contract mapping with declared-permission enforcement. */
public class PluginToolAdapterTest {

    @Test
    public void declaredToolCanBeInvoked() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-adapter-");
        PluginProcess process = new PluginProcess(PluginTestSupport.executable(),
            PluginTestSupport.arguments(), directory);
        try {
            process.start();
            PluginManifest manifest = manifestWith("[\"tool:echo\"]", "[\"tool:echo\"]", true);
            PluginToolAdapter adapter = new PluginToolAdapter(manifest, process, "echo");
            Assertions.assertEquals("plugin_fixture_echo", adapter.name());
            Assertions.assertTrue(adapter.description().contains("echo"));
            Assertions.assertTrue(adapter.inputSchemaJson().contains("object"));
            ToolResult result = adapter.execute("{\"text\":\"ping\"}");
            Assertions.assertTrue(result.isOk(), result.getError());
            Assertions.assertTrue(result.getOutput().contains("ping"), result.getOutput());
        } finally {
            process.close();
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void missingPermissionDeniesWithoutContactingProcess() throws Exception {
        PluginManifest manifest = manifestWith("[\"tool:echo\"]", "[]", true);
        PluginToolAdapter adapter = new PluginToolAdapter(manifest, null, "echo");
        ToolResult result = adapter.execute("{}");
        Assertions.assertFalse(result.isOk());
        Assertions.assertTrue(result.getError().contains("permission"), result.getError());
    }

    @Test
    public void untrustedPluginDeniesWithoutContactingProcess() throws Exception {
        PluginManifest manifest = manifestWith("[\"tool:echo\"]", "[\"tool:echo\"]", false);
        PluginToolAdapter adapter = new PluginToolAdapter(manifest, null, "echo");
        ToolResult result = adapter.execute("{}");
        Assertions.assertFalse(result.isOk());
        Assertions.assertTrue(result.getError().contains("Untrusted"), result.getError());
    }

    @Test
    public void undeclaredCapabilityIsDenied() throws Exception {
        PluginManifest manifest = manifestWith("[]", "[\"tool:echo\"]", true);
        PluginToolAdapter adapter = new PluginToolAdapter(manifest, null, "echo");
        ToolResult result = adapter.execute("{}");
        Assertions.assertFalse(result.isOk());
        Assertions.assertTrue(result.getError().contains("does not declare tool"), result.getError());
    }

    private static PluginManifest manifestWith(String capabilities, String permissions,
            boolean trusted) throws Exception {
        String json = PluginTestSupport.manifestJson("fixture", trusted,
            PluginTestSupport.executable(), "entry.bin", PluginTestSupport.zeroHash(),
            capabilities, permissions);
        return PluginManifest.parse(json);
    }
}
