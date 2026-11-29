package com.tetherolide.mcp.http;

/** Configuration for one HTTP or SSE MCP server. */
public class HttpMcpConfig {

    private String endpoint;
    private String tokenReference;
    private String protocolVersion;
    private boolean trusted;
    private boolean enabled;

    public HttpMcpConfig() {
        this.endpoint = "";
        this.tokenReference = "";
        this.protocolVersion = "2025-06-18";
        this.trusted = false;
        this.enabled = true;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String value) {
        this.endpoint = value;
    }

    public String getTokenReference() {
        return tokenReference;
    }

    public void setTokenReference(String value) {
        this.tokenReference = value;
    }

    public String getProtocolVersion() {
        return protocolVersion;
    }

    public void setProtocolVersion(String value) {
        this.protocolVersion = value;
    }

    public boolean isTrusted() {
        return trusted;
    }

    public void setTrusted(boolean value) {
        this.trusted = value;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean value) {
        this.enabled = value;
    }
}
