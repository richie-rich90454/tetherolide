package com.tetherolide.mcp;

import com.tetherolide.mcp.http.HttpMcpClient;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;

/** Exposes one HTTP/SSE MCP tool through the native tool contract. */
public class HttpMcpToolAdapter implements Tool {

    private final McpEndpoint endpoint;
    private final McpToolInfo info;
    private final boolean trusted;

    public HttpMcpToolAdapter(HttpMcpClient clientValue, McpToolInfo infoValue,
            boolean trustedValue) {
        this((McpEndpoint) clientValue, infoValue, trustedValue);
    }

    public HttpMcpToolAdapter(McpEndpoint endpointValue, McpToolInfo infoValue,
            boolean trustedValue) {
        this.endpoint = endpointValue;
        this.info = infoValue;
        this.trusted = trustedValue;
    }

    public String name() {
        return "mcp_" + info.getName();
    }

    public String description() {
        return info.getDescription();
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\"}";
    }

    public ToolResult execute(String argumentsJson) {
        if (!trusted) {
            return ToolResult.failure("Untrusted MCP tools are denied by policy");
        }
        if (endpoint == null) {
            return ToolResult.failure("MCP server is not connected");
        }
        try {
            String params = "{\"name\":" + McpJson.quote(info.getName())
                + ",\"arguments\":" + argumentsJson + "}";
            String result = endpoint.request("tools/call", params, 30);
            return ToolResult.success(result);
        } catch (Exception error) {
            return ToolResult.failure(error.getMessage());
        }
    }
}
