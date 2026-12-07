package com.tetherolide.mcp;

import com.tetherolide.tool.SimpleToolRegistry;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Listing counts and pagination depth are bounded regardless of server behavior. */
public final class McpBoundsTest {

    @TempDir
    Path tempDir;

    @Test
    public void resourceParsingKeepsAtMostTheMaximum() {
        StringBuilder json = new StringBuilder("{\"resources\":[");
        for (int index = 0; index < McpDiscovery.MAX_LIST_ITEMS + 50; index++) {
            if (index > 0) {
                json.append(',');
            }
            json.append("{\"uri\":\"file:///x").append(index).append("\"}");
        }
        json.append("]}");
        List<McpResourceInfo> resources = McpDiscovery.parseResources(json.toString());
        Assertions.assertEquals(McpDiscovery.MAX_LIST_ITEMS, resources.size());
    }

    @Test
    public void endlessPaginationTerminates() throws Exception {
        McpManager manager = new McpManager(
            McpTestSupport.configFile(tempDir,
                McpTestSupport.stdioConfig("fixture", "endless-pages")),
            new SimpleToolRegistry());
        try {
            Assertions.assertEquals(1, manager.start());
            McpServerStatus status = manager.serverStatus("fixture");
            Assertions.assertNotNull(status);
            // One entry per page, and the page loop is capped.
            Assertions.assertTrue(status.getResources().size() <= 16,
                "resources: " + status.getResources().size());
        } finally {
            manager.stop();
        }
    }

    @Test
    public void malformedListingYieldsNothing() {
        Assertions.assertTrue(McpDiscovery.parseResources("not json").isEmpty());
        Assertions.assertTrue(McpDiscovery.parsePrompts("{\"prompts\":").isEmpty());
    }

    @Test
    public void oversizedUriIsRejected() throws Exception {
        McpManager manager = new McpManager(tempDir.resolve("missing.json"),
            new SimpleToolRegistry());
        try {
            StringBuilder uri = new StringBuilder("file:///");
            for (int index = 0; index < 3000; index++) {
                uri.append('a');
            }
            manager.readResource("fixture", uri.toString());
            Assertions.fail("an oversized URI must be rejected");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("size limit"),
                expected.getMessage());
        } finally {
            manager.stop();
        }
    }
}
