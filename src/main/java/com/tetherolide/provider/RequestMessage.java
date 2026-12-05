package com.tetherolide.provider;

import java.util.ArrayList;
import java.util.List;

/** One message in an inference request. */
public class RequestMessage {

    private String role;
    private String content;
    private final List<ToolCall> toolCalls = new ArrayList<ToolCall>();
    private String toolCallId = "";
    private String toolName = "";
    private boolean toolError;

    public RequestMessage() {
        this.role = "user";
        this.content = "";
    }

    public RequestMessage(String roleValue, String contentValue) {
        this.role = roleValue;
        this.content = contentValue;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String value) {
        this.role = value;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String value) {
        this.content = value;
    }

    public List<ToolCall> getToolCalls() {
        return toolCalls;
    }

    public String getToolCallId() {
        return toolCallId;
    }

    public void setToolCallId(String value) {
        this.toolCallId = value == null ? "" : value;
    }

    public String getToolName() {
        return toolName;
    }

    public void setToolName(String value) {
        this.toolName = value == null ? "" : value;
    }

    public boolean isToolError() {
        return toolError;
    }

    public void setToolError(boolean value) {
        this.toolError = value;
    }
}
