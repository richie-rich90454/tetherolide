package com.tetherolide.mcp;

/** One resource advertised by an MCP server. */
public class McpResourceInfo {

    private String uri;
    private String name;
    private String description;
    private String mimeType;

    public McpResourceInfo() {
        this.uri = "";
        this.name = "";
        this.description = "";
        this.mimeType = "";
    }

    public String getUri() {
        return uri;
    }

    public void setUri(String value) {
        this.uri = value;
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

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String value) {
        this.mimeType = value;
    }
}
