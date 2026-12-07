package com.tetherolide.policy;

import java.util.UUID;

/** One declarative rule. More specific rules win; deny always beats allow. */
public class PermissionRule {

    /** No resource bound is declared for this dimension. */
    public static final long NO_LIMIT = -1L;

    /** No process-count bound is declared. */
    public static final int NO_PROCESS_LIMIT = -1;

    private UUID id;
    private PermissionOutcome effect;
    private String workspace;
    private String project;
    private String tool;
    private String operation;
    private String pathPattern;
    private String fileType;
    private String commandPattern;
    private String mcpServer;
    private String mcpTool;
    private long maxEstimatedTokens;
    private long maxEstimatedBytes;
    private int maxProcessCount;
    private int priority;
    private boolean enabled;

    public PermissionRule() {
        this.id = com.tetherolide.domain.Ids.newId();
        this.effect = PermissionOutcome.ASK;
        this.workspace = "*";
        this.project = "*";
        this.tool = "*";
        this.operation = "*";
        this.pathPattern = "*";
        this.fileType = "*";
        this.commandPattern = "*";
        this.mcpServer = "*";
        this.mcpTool = "*";
        this.maxEstimatedTokens = NO_LIMIT;
        this.maxEstimatedBytes = NO_LIMIT;
        this.maxProcessCount = NO_PROCESS_LIMIT;
        this.enabled = true;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID value) {
        this.id = value;
    }

    public PermissionOutcome getEffect() {
        return effect;
    }

    public void setEffect(PermissionOutcome value) {
        this.effect = value;
    }

    public String getWorkspace() {
        return workspace;
    }

    public void setWorkspace(String value) {
        this.workspace = value;
    }

    public String getProject() {
        return project;
    }

    public void setProject(String value) {
        this.project = value;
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

    public String getPathPattern() {
        return pathPattern;
    }

    public void setPathPattern(String value) {
        this.pathPattern = value;
    }

    public String getFileType() {
        return fileType;
    }

    public void setFileType(String value) {
        this.fileType = value;
    }

    public String getCommandPattern() {
        return commandPattern;
    }

    public void setCommandPattern(String value) {
        this.commandPattern = value;
    }

    public String getMcpServer() {
        return mcpServer;
    }

    public void setMcpServer(String value) {
        this.mcpServer = value;
    }

    public String getMcpTool() {
        return mcpTool;
    }

    public void setMcpTool(String value) {
        this.mcpTool = value;
    }

    public long getMaxEstimatedTokens() {
        return maxEstimatedTokens;
    }

    public void setMaxEstimatedTokens(long value) {
        this.maxEstimatedTokens = value;
    }

    public long getMaxEstimatedBytes() {
        return maxEstimatedBytes;
    }

    public void setMaxEstimatedBytes(long value) {
        this.maxEstimatedBytes = value;
    }

    public int getMaxProcessCount() {
        return maxProcessCount;
    }

    public void setMaxProcessCount(int value) {
        this.maxProcessCount = value;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int value) {
        this.priority = value;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean value) {
        this.enabled = value;
    }
}
