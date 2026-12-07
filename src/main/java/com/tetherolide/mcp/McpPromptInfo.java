package com.tetherolide.mcp;

/** One prompt advertised by an MCP server. */
public class McpPromptInfo {

    private String name;
    private String description;
    private String argumentsJson;

    public McpPromptInfo() {
        this.name = "";
        this.description = "";
        this.argumentsJson = "[]";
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

    /** Raw, bounded arguments array so unknown fields are not lost. */
    public String getArgumentsJson() {
        return argumentsJson;
    }

    public void setArgumentsJson(String value) {
        this.argumentsJson = value;
    }
}
