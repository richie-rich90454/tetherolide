package com.tetherolide.mcp;

import java.util.ArrayList;
import java.util.List;

/** Snapshot of one MCP server: what the last handshake actually reported. */
public class McpServerStatus {

    private String id;
    private String name;
    private String transport;
    private boolean connected;
    private String negotiatedVersion;
    private String lastError;
    private String lastNotification;
    private List<McpToolInfo> tools;
    private List<McpResourceInfo> resources;
    private List<McpResourceTemplateInfo> resourceTemplates;
    private List<McpPromptInfo> prompts;

    public McpServerStatus() {
        this.id = "";
        this.name = "";
        this.transport = "";
        this.negotiatedVersion = "";
        this.lastError = "";
        this.lastNotification = "";
        this.tools = new ArrayList<McpToolInfo>();
        this.resources = new ArrayList<McpResourceInfo>();
        this.resourceTemplates = new ArrayList<McpResourceTemplateInfo>();
        this.prompts = new ArrayList<McpPromptInfo>();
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

    public String getTransport() {
        return transport;
    }

    public void setTransport(String value) {
        this.transport = value;
    }

    public boolean isConnected() {
        return connected;
    }

    public void setConnected(boolean value) {
        this.connected = value;
    }

    public String getNegotiatedVersion() {
        return negotiatedVersion;
    }

    public void setNegotiatedVersion(String value) {
        this.negotiatedVersion = value;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String value) {
        this.lastError = value;
    }

    public String getLastNotification() {
        return lastNotification;
    }

    public void setLastNotification(String value) {
        this.lastNotification = value;
    }

    public List<McpToolInfo> getTools() {
        return tools;
    }

    public void setTools(List<McpToolInfo> value) {
        this.tools = value;
    }

    public List<McpResourceInfo> getResources() {
        return resources;
    }

    public void setResources(List<McpResourceInfo> value) {
        this.resources = value;
    }

    public List<McpResourceTemplateInfo> getResourceTemplates() {
        return resourceTemplates;
    }

    public void setResourceTemplates(List<McpResourceTemplateInfo> value) {
        this.resourceTemplates = value;
    }

    public List<McpPromptInfo> getPrompts() {
        return prompts;
    }

    public void setPrompts(List<McpPromptInfo> value) {
        this.prompts = value;
    }
}
