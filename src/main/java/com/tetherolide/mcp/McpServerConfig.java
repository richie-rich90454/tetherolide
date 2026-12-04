package com.tetherolide.mcp;

/** Configuration for one out-of-process MCP server. */
public final class McpServerConfig {

    private String id;
    private String name;
    private String command;
    private String arguments;
    private String protocolVersion;
    private String transport;
    private String endpoint;
    private String tokenReference;
    private boolean trusted;
    private boolean enabled;

    public McpServerConfig() {
        this.id = "";
        this.name = "";
        this.command = "";
        this.arguments = "";
        this.protocolVersion = "2025-06-18";
        this.transport = "stdio";
        this.endpoint = "";
        this.tokenReference = "";
        this.trusted = false;
        this.enabled = true;
    }

    public String getId() {
        return id;
    }

    public void setId(String value) {
        this.id = value;
    }

    public String getName() {
        return name;
    }

    public void setName(String value) {
        this.name = value;
    }

    public String getCommand() {
        return command;
    }

    public void setCommand(String value) {
        this.command = value;
    }

    public String getArguments() {
        return arguments;
    }

    public void setArguments(String value) {
        this.arguments = value;
    }

    public String getProtocolVersion() {
        return protocolVersion;
    }

    public void setProtocolVersion(String value) {
        this.protocolVersion = value;
    }

    public String getTransport() {
        return transport;
    }

    public void setTransport(String value) {
        // Only the supported transports are accepted; anything else stays stdio.
        if ("http".equals(value) || "sse".equals(value)) {
            this.transport = value;
        } else {
            this.transport = "stdio";
        }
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
