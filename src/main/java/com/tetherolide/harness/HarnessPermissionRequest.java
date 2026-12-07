package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import com.tetherolide.policy.ToolOperation;
import java.util.Locale;

/**
 * One action an external harness wants to run, described in the dimensions the
 * permission engine understands. Built by the adapter, not by the harness.
 */
public class HarnessPermissionRequest {

    private String harnessId;
    private String sessionId;
    private String workspace;
    private String tool;
    private String operation;
    private String command;
    private String path;
    private boolean approved;

    public HarnessPermissionRequest() {
        this.harnessId = "";
        this.sessionId = "";
        this.workspace = "";
        this.tool = "";
        this.operation = "";
        this.command = "";
        this.path = "";
        this.approved = false;
    }

    /** Builds a request from a classified harness event. */
    public static HarnessPermissionRequest fromEvent(String harnessIdValue,
            String sessionIdValue, String workspaceValue, HarnessEvent event,
            boolean approvedValue) {
        HarnessPermissionRequest request = new HarnessPermissionRequest();
        request.setHarnessId(harnessIdValue == null ? "" : harnessIdValue);
        request.setSessionId(sessionIdValue == null ? "" : sessionIdValue);
        request.setWorkspace(workspaceValue == null ? "" : workspaceValue);
        request.setApproved(approvedValue);
        if (event == null) {
            request.setOperation("unknown");
            return request;
        }
        String toolName = event.getToolName();
        String payload = event.getPayloadJson();
        request.setTool(toolName);
        String command = McpJson.field(payload, "command");
        if (command.length() == 0) {
            command = McpJson.field(payload, "cmd");
        }
        request.setCommand(command);
        String path = McpJson.field(payload, "path");
        if (path.length() == 0) {
            path = McpJson.field(payload, "uri");
        }
        request.setPath(path);
        request.setOperation(operationFor(toolName, command, payload));
        return request;
    }

    private static String operationFor(String toolName, String command, String payload) {
        if (command.length() > 0) {
            return "execute";
        }
        String lower = toolName == null ? "" : toolName.toLowerCase(Locale.ROOT);
        if (lower.indexOf("shell") >= 0 || lower.indexOf("command") >= 0
                || lower.indexOf("exec") >= 0 || lower.indexOf("terminal") >= 0) {
            return "execute";
        }
        return ToolOperation.forCall(toolName, payload);
    }

    public String getHarnessId() {
        return harnessId;
    }

    public void setHarnessId(String value) {
        this.harnessId = value;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String value) {
        this.sessionId = value;
    }

    public String getWorkspace() {
        return workspace;
    }

    public void setWorkspace(String value) {
        this.workspace = value;
    }

    public String getTool() {
        return tool;
    }

    public void setTool(String value) {
        this.tool = value;
    }

    public String getOperation() {
        return operation;
    }

    public void setOperation(String value) {
        this.operation = value;
    }

    public String getCommand() {
        return command;
    }

    public void setCommand(String value) {
        this.command = value;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String value) {
        this.path = value;
    }

    /** True only when a user or upstream flow already approved an ASK decision. */
    public boolean isApproved() {
        return approved;
    }

    public void setApproved(boolean value) {
        this.approved = value;
    }
}
