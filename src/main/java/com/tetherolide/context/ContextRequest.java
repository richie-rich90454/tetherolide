package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.ModelDescriptor;
import java.util.ArrayList;
import java.util.List;

/**
 * All inputs to one context assembly. The legacy ContextBuilder overloads fill this
 * with empty extras so their behavior is unchanged; richer callers set the profile,
 * model, application instructions and project files explicitly.
 */
public class ContextRequest {

    private String systemInstruction = "";
    private String applicationInstruction = "";
    private String workspaceInstruction = "";
    private String toolsJson = "";
    private String projectContext = "";
    private List<FileContext> projectFiles = new ArrayList<FileContext>();
    private String summary = "";
    private List<RetrievedItem> retrieved;
    private List<ChatMessage> history;
    private int maxContextTokens;
    private long knownPromptTokens = -1L;
    private ContextProfile profile;
    private ModelDescriptor model;
    private boolean untrustedEnvelope = true;

    public String getSystemInstruction() {
        return systemInstruction;
    }

    public void setSystemInstruction(String value) {
        this.systemInstruction = value == null ? "" : value;
    }

    public String getApplicationInstruction() {
        return applicationInstruction;
    }

    public void setApplicationInstruction(String value) {
        this.applicationInstruction = value == null ? "" : value;
    }

    public String getWorkspaceInstruction() {
        return workspaceInstruction;
    }

    public void setWorkspaceInstruction(String value) {
        this.workspaceInstruction = value == null ? "" : value;
    }

    public String getToolsJson() {
        return toolsJson;
    }

    public void setToolsJson(String value) {
        this.toolsJson = value == null ? "" : value;
    }

    public String getProjectContext() {
        return projectContext;
    }

    public void setProjectContext(String value) {
        this.projectContext = value == null ? "" : value;
    }

    public List<FileContext> getProjectFiles() {
        return projectFiles;
    }

    public void setProjectFiles(List<FileContext> value) {
        this.projectFiles = value == null ? new ArrayList<FileContext>() : value;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String value) {
        this.summary = value == null ? "" : value;
    }

    public List<RetrievedItem> getRetrieved() {
        return retrieved;
    }

    public void setRetrieved(List<RetrievedItem> value) {
        this.retrieved = value;
    }

    public List<ChatMessage> getHistory() {
        return history;
    }

    public void setHistory(List<ChatMessage> value) {
        this.history = value;
    }

    public int getMaxContextTokens() {
        return maxContextTokens;
    }

    public void setMaxContextTokens(int value) {
        this.maxContextTokens = value;
    }

    public long getKnownPromptTokens() {
        return knownPromptTokens;
    }

    public void setKnownPromptTokens(long value) {
        this.knownPromptTokens = value;
    }

    public ContextProfile getProfile() {
        return profile;
    }

    public void setProfile(ContextProfile value) {
        this.profile = value;
    }

    public ModelDescriptor getModel() {
        return model;
    }

    public void setModel(ModelDescriptor value) {
        this.model = value;
    }

    /**
     * Whether non-application-authored text is wrapped in an untrusted-content
     * envelope. On by default for this full assembly path; the legacy overloads
     * turn it off so their bytes stay unchanged.
     */
    public boolean isUntrustedEnvelope() {
        return untrustedEnvelope;
    }

    public void setUntrustedEnvelope(boolean value) {
        this.untrustedEnvelope = value;
    }
}
