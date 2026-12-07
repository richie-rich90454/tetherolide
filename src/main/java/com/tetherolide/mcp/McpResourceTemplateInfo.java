package com.tetherolide.mcp;

/** One parameterized resource template advertised by an MCP server. */
public class McpResourceTemplateInfo {

    private String uriTemplate;
    private String name;
    private String description;
    private String mimeType;

    public McpResourceTemplateInfo() {
        this.uriTemplate = "";
        this.name = "";
        this.description = "";
        this.mimeType = "";
    }

    public String getUriTemplate() {
        return uriTemplate;
    }

    public void setUriTemplate(String value) {
        this.uriTemplate = value;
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
