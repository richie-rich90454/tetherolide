package com.tetherolide.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tetherolide.mcp.http.EmptyTokenSource;
import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Tool schemas are forwarded, bounded, and fall back safely; config errors are visible. */
class McpManagerSchemaTest {

    @Test
    void parsesAdvertisedInputSchema() {
        String json = "{\"tools\":[{\"name\":\"echo\",\"description\":\"returns text\","
            + "\"inputSchema\":{\"type\":\"object\",\"properties\":"
            + "{\"text\":{\"type\":\"string\"}}}}]}";
        List<McpManager.ParsedTool> tools = McpManager.parseTools(json);
        assertEquals(1, tools.size());
        assertEquals("echo", tools.get(0).info.getName());
        assertTrue(tools.get(0).inputSchema.contains("\"properties\""));
        assertTrue(tools.get(0).inputSchema.contains("\"text\""));
    }

    @Test
    void schemaToolUsesAdvertisedSchemaAndFallsBack() {
        Tool delegate = new NamedTool();
        McpManager.SchemaTool forwarded = new McpManager.SchemaTool(delegate,
            "{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}}}");
        assertTrue(forwarded.inputSchemaJson().contains("\"text\""));
        assertEquals("echo", forwarded.name());

        McpManager.SchemaTool missing = new McpManager.SchemaTool(delegate, "");
        assertEquals("{\"type\":\"object\"}", missing.inputSchemaJson());

        McpManager.SchemaTool malformed = new McpManager.SchemaTool(delegate, "not-json");
        assertEquals("{\"type\":\"object\"}", malformed.inputSchemaJson());
    }

    @Test
    void oversizedSchemaIsDropped() {
        StringBuilder big = new StringBuilder("{\"type\":\"object\",\"description\":\"");
        for (int index = 0; index < 20000; index++) {
            big.append('x');
        }
        big.append("\"}");
        String json = "{\"tools\":[{\"name\":\"big\",\"inputSchema\":"
            + big.toString() + "}]}";
        List<McpManager.ParsedTool> tools = McpManager.parseTools(json);
        assertEquals(1, tools.size());
        assertEquals("", tools.get(0).inputSchema);
    }

    @Test
    void corruptConfigSurfacesAnErrorInsteadOfSilence() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-mcp-corrupt-");
        try {
            Path path = directory.resolve("mcp-servers.json");
            Files.write(path, "{\"not\":\"an array\",".getBytes(StandardCharsets.UTF_8));
            McpManager manager = new McpManager(path, new SimpleToolRegistry(),
                new EmptyTokenSource());
            manager.configs();
            assertTrue(manager.getLastError().contains("malformed"), manager.getLastError());
        } finally {
            Files.deleteIfExists(directory.resolve("mcp-servers.json"));
            Files.deleteIfExists(directory);
        }
    }

    private static final class NamedTool implements Tool {

        public String name() {
            return "echo";
        }

        public String description() {
            return "returns text";
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\"}";
        }

        public ToolResult execute(String argumentsJson) {
            return ToolResult.success("ok");
        }
    }
}
