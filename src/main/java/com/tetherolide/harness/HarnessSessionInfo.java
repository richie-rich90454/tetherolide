package com.tetherolide.harness;

/** Snapshot of what an adapter knows about one harness session. */
public class HarnessSessionInfo {

    private String sessionId;
    private String workspace;
    private String state;
    private String model;
    private String provider;
    private String lastEvent;

    public HarnessSessionInfo(String sessionIdValue) {
        this.sessionId = sessionIdValue == null ? "" : sessionIdValue;
        this.workspace = "";
        this.state = "unknown";
        this.model = "";
        this.provider = "";
        this.lastEvent = "";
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

    public String getState() {
        return state;
    }

    public void setState(String value) {
        this.state = value;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String value) {
        this.model = value;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String value) {
        this.provider = value;
    }

    public String getLastEvent() {
        return lastEvent;
    }

    public void setLastEvent(String value) {
        this.lastEvent = value;
    }
}
