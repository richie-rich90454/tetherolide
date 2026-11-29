package com.tetherolide.policy;

import java.util.UUID;

/** A single proposed operation requiring authorization. */
public class PermissionRequest {

    private UUID id;
    private String workspace;
    private String agentId;
    private String providerId;
    private String accountId;
    private String harnessId;
    private String tool;
    private String operation;
    private String path;
    private String command;
    private String networkDestination;
    private boolean destructive;
    private boolean outsideWorkspace;

    public PermissionRequest() {
        this.id = com.tetherolide.domain.Ids.newId();
        this.workspace = "";
        this.agentId = "";
        this.providerId = "";
        this.accountId = "";
        this.harnessId = "";
        this.tool = "";
        this.operation = "";
        this.path = "";
        this.command = "";
        this.networkDestination = "";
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
}
