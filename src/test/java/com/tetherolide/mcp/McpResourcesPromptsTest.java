package com.tetherolide.mcp;

import com.tetherolide.tool.SimpleToolRegistry;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Resource, template and prompt discovery plus reads over a stdio fixture. */
public final class McpResourcesPromptsTest {

    @TempDir
    Path tempDir;

    @Test
    public void discoversResourcesTemplatesPromptsAndReadsThem() throws Exception {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        McpManager manager = new McpManager(
            McpTestSupport.configFile(tempDir, McpTestSupport.stdioConfig("fixture", "")),
            registry);
        try {
            Assertions.assertEquals(1, manager.start());
            McpServerStatus status = manager.serverStatus("fixture");
            Assertions.assertNotNull(status);
            Assertions.assertTrue(status.isConnected());
            Assertions.assertEquals("2025-06-18", status.getNegotiatedVersion());
            // Two pages were followed, so both resources are present.
            Assertions.assertEquals(2, status.getResources().size());
            Assertions.assertEquals(1, status.getResourceTemplates().size());
            Assertions.assertEquals(1, status.getPrompts().size());
            Assertions.assertTrue(status.getPrompts().get(0).getArgumentsJson().contains("text"),
                status.getPrompts().get(0).getArgumentsJson());

            String resource = manager.readResource("fixture", "file:///a.txt");
            Assertions.assertTrue(resource.contains("body:file:///a.txt"), resource);
            String prompt = manager.runPrompt("fixture", "summarize", "{\"text\":\"hi\"}");
            Assertions.assertTrue(prompt.contains("Prompt summarize"), prompt);
            Assertions.assertTrue(manager.subscribe("fixture", "file:///a.txt"));
            Assertions.assertTrue(manager.unsubscribe("fixture", "file:///a.txt"));
        } finally {
            manager.stop();
        }
    }

    @Test
    public void invalidUriIsRejectedBeforeAnyServerContact() throws Exception {
        McpManager manager = new McpManager(tempDir.resolve("missing.json"),
            new SimpleToolRegistry());
        try {
            manager.readResource("fixture", "file:///bad uri");
            Assertions.fail("a URI with whitespace must be rejected");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("whitespace"),
                expected.getMessage());
        }
        try {
            manager.readResource("fixture", "");
            Assertions.fail("an empty URI must be rejected");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("required"),
                expected.getMessage());
        }
    }

    @Test
    public void promptArgumentsMustBeAnObject() throws Exception {
        McpManager manager = new McpManager(tempDir.resolve("missing.json"),
            new SimpleToolRegistry());
        try {
            manager.runPrompt("fixture", "summarize", "[]");
            Assertions.fail("array arguments must be rejected");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("JSON object"),
                expected.getMessage());
        }
    }
}
