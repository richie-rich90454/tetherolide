package com.tetherolide.mcp;

import com.tetherolide.tool.ToolResult;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests MCP configuration parsing and the untrusted-tool denial boundary. */
public class McpClientTest {

    @Test
    public void parsesConfigurations() {
        String json = "[{\"id\":\"local\",\"name\":\"Local\","
            + "\"command\":\"java\",\"arguments\":\"-jar server.jar\","
            + "\"trusted\":false,\"enabled\":true}]";
        List<McpServerConfig> configs = McpJson.parseConfigs(json);
        Assertions.assertEquals(1, configs.size());
        Assertions.assertEquals("local", configs.get(0).getId());
        Assertions.assertEquals("-jar server.jar", configs.get(0).getArguments());
        Assertions.assertFalse(configs.get(0).isTrusted());
    }

    @Test
    public void untrustedToolsAreDeniedWithoutContactingAnyServer() {
        McpToolInfo info = new McpToolInfo();
        info.setName("dangerous");
        McpToolAdapter tool = new McpToolAdapter(null, info, false);
        ToolResult result = tool.execute("{}");
        Assertions.assertFalse(result.isOk());
        Assertions.assertTrue(result.getError().contains("Untrusted"));
        Assertions.assertEquals("mcp_dangerous", tool.name());
    }

    @Test
    public void jsonStringsAreEscaped() {
        Assertions.assertEquals("\"a\\\"b\"", McpJson.quote("a\"b"));
    }
}
