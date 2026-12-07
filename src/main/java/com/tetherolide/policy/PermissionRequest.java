package com.tetherolide.policy;

import java.util.UUID;

/** A single proposed operation requiring authorization. */
public class PermissionRequest {

    /** Sentinel for an estimate the caller did not declare. */
    public static final long UNKNOWN_ESTIMATE = -1L;

    /** Sentinel for a process count the caller did not declare. */
    public static final int UNKNOWN_PROCESS_COUNT = -1;

    private UUID id;
    private String workspace;
    private String agentId;
    private String providerId;
    private String accountId;
    private String harnessId;
    private String project;
    private String tool;
    private String operation;
    private String path;
    private String fileType;
    private String command;
    private String networkDestination;
    private String mcpServer;
    private String mcpTool;
    private long estimatedTokens;
    private long estimatedBytes;
    private int processCount;
    private boolean destructive;
    private boolean outsideWorkspace;
    private boolean untrustedContent;

    public PermissionRequest() {
        this.id = com.tetherolide.domain.Ids.newId();
        this.workspace = "";
        this.agentId = "";
        this.providerId = "";
        this.accountId = "";
        this.harnessId = "";
        this.project = "";
        this.tool = "";
        this.operation = "";
        this.path = "";
        this.fileType = "";
        this.command = "";
        this.networkDestination = "";
        this.mcpServer = "";
        this.mcpTool = "";
        this.estimatedTokens = UNKNOWN_ESTIMATE;
        this.estimatedBytes = UNKNOWN_ESTIMATE;
        this.processCount = UNKNOWN_PROCESS_COUNT;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID value) {
        this.id = value;
    }

    public String getWorkspace() {
        return workspace;
    }

    public void setWorkspace(String value) {
        this.workspace = value;
    }

    public String getAgentId() {
        return agentId;
    }

    public void setAgentId(String value) {
        this.agentId = value;
    }

    public String getProviderId() {
        return providerId;
    }

    public void setProviderId(String value) {
        this.providerId = value;
    }

    public String getAccountId() {
        return accountId;
    }

    public void setAccountId(String value) {
        this.accountId = value;
    }

    public String getHarnessId() {
        return harnessId;
    }

    public void setHarnessId(String value) {
        this.harnessId = value;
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

    public String getPath() {
        return path;
    }

    public void setPath(String value) {
        this.path = value;
    }

    /** Extension (".java") or detected content type ("text/markdown") of the target. */
    public String getFileType() {
        return fileType;
    }

    public void setFileType(String value) {
        this.fileType = value;
    }

    public String getCommand() {
        return command;
    }

    public void setCommand(String value) {
        this.command = value;
    }

    public String getNetworkDestination() {
        return networkDestination;
    }

    public void setNetworkDestination(String value) {
        this.networkDestination = value;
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

    /** Declared token estimate, or {@link #UNKNOWN_ESTIMATE} when not declared. */
    public long getEstimatedTokens() {
        return estimatedTokens;
    }

    public void setEstimatedTokens(long value) {
        this.estimatedTokens = value;
    }

    /** Declared byte estimate, or {@link #UNKNOWN_ESTIMATE} when not declared. */
    public long getEstimatedBytes() {
        return estimatedBytes;
    }

    public void setEstimatedBytes(long value) {
        this.estimatedBytes = value;
    }

    /** Declared process count, or {@link #UNKNOWN_PROCESS_COUNT} when not declared. */
    public int getProcessCount() {
        return processCount;
    }

    public void setProcessCount(int value) {
        this.processCount = value;
    }

    public boolean isDestructive() {
        return destructive;
    }

    public void setDestructive(boolean value) {
        this.destructive = value;
    }

    public boolean isOutsideWorkspace() {
        return outsideWorkspace;
    }

    public void setOutsideWorkspace(boolean value) {
        this.outsideWorkspace = value;
    }

    /**
     * True when this request was produced after untrusted tool output or document
     * content entered the run. It marks provenance only; it does not prove the
     * request is safe or unsafe.
     */
    public boolean isUntrustedContent() {
        return untrustedContent;
    }

    public void setUntrustedContent(boolean value) {
        this.untrustedContent = value;
    }
}
