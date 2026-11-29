package com.tetherolide.agent.subagent;

import com.tetherolide.agent.AgentBudget;
import com.tetherolide.agent.ApprovalHandler;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.policy.PermissionEngine;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.tool.ToolRegistry;
import java.util.UUID;

/** One bounded delegation request from a parent run to a child agent. */
public class SubagentRequest {

    private UUID parentRunId;
    private String task;
    private String workspace;
    private String modelId;
    private ProviderAccount account;
    private ProviderAdapter adapter;
    private ToolRegistry tools;
    private PermissionEngine permissions;
    private ApprovalHandler approvals;
    private AgentBudget budget;
    private int depth;

    public UUID getParentRunId() {
        return parentRunId;
    }

    public void setParentRunId(UUID value) {
        this.parentRunId = value;
    }

    public String getTask() {
        return task;
    }

    public void setTask(String value) {
        this.task = value;
    }

    public String getWorkspace() {
        return workspace;
    }

    public void setWorkspace(String value) {
        this.workspace = value;
    }

    public String getModelId() {
        return modelId;
    }

    public void setModelId(String value) {
        this.modelId = value;
    }

    public ProviderAccount getAccount() {
        return account;
    }

    public void setAccount(ProviderAccount value) {
        this.account = value;
    }

    public ProviderAdapter getAdapter() {
        return adapter;
    }

    public void setAdapter(ProviderAdapter value) {
        this.adapter = value;
    }

    public ToolRegistry getTools() {
        return tools;
    }

    public void setTools(ToolRegistry value) {
        this.tools = value;
    }

    public PermissionEngine getPermissions() {
        return permissions;
    }

    public void setPermissions(PermissionEngine value) {
        this.permissions = value;
    }

    public ApprovalHandler getApprovals() {
        return approvals;
    }

    public void setApprovals(ApprovalHandler value) {
        this.approvals = value;
    }

    public AgentBudget getBudget() {
        return budget;
    }

    public void setBudget(AgentBudget value) {
        this.budget = value;
    }

    public int getDepth() {
        return depth;
    }

    public void setDepth(int value) {
        this.depth = value;
    }
}
