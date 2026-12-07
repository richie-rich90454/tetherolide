package com.tetherolide.harness;

/**
 * Identity and capability declaration for an execution harness.
 *
 * <p>Each capability is a nullable Boolean: true means the harness declares
 * support, false means it declares no support, and null means the harness has
 * not reported either way. Callers must treat null as unknown, never as false.</p>
 */
public class HarnessDescriptor {

    private String id;
    private String displayName;
    private String version;
    private boolean experimental;
    private boolean available;
    private Boolean streaming;
    private Boolean tools;
    private Boolean approvals;
    private Boolean artifacts;
    private Boolean sessions;
    private Boolean modelSelection;
    private Boolean structuredEvents;

    public HarnessDescriptor() {
        this.id = "";
        this.displayName = "";
        this.version = "";
    }

    public String getId() {
        return id;
    }

    public void setId(String value) {
        this.id = value;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String value) {
        this.displayName = value;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String value) {
        this.version = value;
    }

    public boolean isExperimental() {
        return experimental;
    }

    public void setExperimental(boolean value) {
        this.experimental = value;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setAvailable(boolean value) {
        this.available = value;
    }

    /** Null when unknown. */
    public Boolean getStreaming() {
        return streaming;
    }

    public void setStreaming(Boolean value) {
        this.streaming = value;
    }

    public boolean supportsStreaming() {
        return Boolean.TRUE.equals(streaming);
    }

    /** Null when unknown. */
    public Boolean getTools() {
        return tools;
    }

    public void setTools(Boolean value) {
        this.tools = value;
    }

    public boolean supportsTools() {
        return Boolean.TRUE.equals(tools);
    }

    /** Null when unknown. */
    public Boolean getApprovals() {
        return approvals;
    }

    public void setApprovals(Boolean value) {
        this.approvals = value;
    }

    public boolean supportsApprovals() {
        return Boolean.TRUE.equals(approvals);
    }

    /** Null when unknown. */
    public Boolean getArtifacts() {
        return artifacts;
    }

    public void setArtifacts(Boolean value) {
        this.artifacts = value;
    }

    public boolean supportsArtifacts() {
        return Boolean.TRUE.equals(artifacts);
    }

    /** Null when unknown. */
    public Boolean getSessions() {
        return sessions;
    }

    public void setSessions(Boolean value) {
        this.sessions = value;
    }

    public boolean supportsSessions() {
        return Boolean.TRUE.equals(sessions);
    }

    /** Null when unknown. */
    public Boolean getModelSelection() {
        return modelSelection;
    }

    public void setModelSelection(Boolean value) {
        this.modelSelection = value;
    }

    public boolean supportsModelSelection() {
        return Boolean.TRUE.equals(modelSelection);
    }

    /** Null when unknown. */
    public Boolean getStructuredEvents() {
        return structuredEvents;
    }

    public void setStructuredEvents(Boolean value) {
        this.structuredEvents = value;
    }

    public boolean supportsStructuredEvents() {
        return Boolean.TRUE.equals(structuredEvents);
    }
}
