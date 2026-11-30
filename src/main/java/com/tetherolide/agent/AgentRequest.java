package com.tetherolide.agent;

import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.policy.PermissionEngine;
import com.tetherolide.provider.ProviderAdapter;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.token.adapters.TokenizerRegistry;
import java.util.UUID;

/** Everything the native engine needs for one bounded execution. */
public class AgentRequest {

    private String task;
    private String workspace;
    private ProviderAccount account;
    private String modelId;
    private ProviderAdapter adapter;
    private ToolRegistry tools;
    private PermissionEngine permissions;
    private ApprovalHandler approvals;
    private AgentBudget budget;
    private TokenizerRegistry tokenizers;
    private UUID parentRunId;
    private AgentRun resumeRun;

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

    public ProviderAccount getAccount() {
        return account;
    }

    public void setAccount(ProviderAccount value) {
        this.account = value;
    }

    public String getModelId() {
        return modelId;
    }

    public void setModelId(String value) {
        this.modelId = value;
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

    public TokenizerRegistry getTokenizers() {
        return tokenizers;
    }

    public void setTokenizers(TokenizerRegistry value) {
        this.tokenizers = value;
    }

    public UUID getParentRunId() {
        return parentRunId;
    }

    public void setParentRunId(UUID value) {
        this.parentRunId = value;
    }

    public AgentRun getResumeRun() {
        return resumeRun;
    }

    public void setResumeRun(AgentRun value) {
        this.resumeRun = value;
    }
}
