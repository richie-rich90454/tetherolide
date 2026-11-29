package com.tetherolide.mcp;

/** One tool advertised by an MCP server. */
public class McpToolInfo {

    private String name;
    private String description;

    public McpToolInfo() {
        this.name = "";
        this.description = "";
    }

    public String getName() {
        return name;
    }

    public void setName(String value) {
        this.name = value;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String value) {
        this.description = value;
    }
}
