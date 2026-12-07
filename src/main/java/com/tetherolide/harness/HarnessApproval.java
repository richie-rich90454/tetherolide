package com.tetherolide.harness;

/** One approval requested by a harness, with the original payload preserved. */
public class HarnessApproval {

    private String id;
    private String sessionId;
    private String kind;
    private String toolName;
    private String payloadJson;

    public HarnessApproval(String idValue, String sessionIdValue, String kindValue,
                           String toolNameValue, String payloadJsonValue) {
        this.id = idValue == null ? "" : idValue;
        this.sessionId = sessionIdValue == null ? "" : sessionIdValue;
        this.kind = kindValue == null ? "" : kindValue;
        this.toolName = toolNameValue == null ? "" : toolNameValue;
        this.payloadJson = payloadJsonValue == null ? "{}" : payloadJsonValue;
    }

    public String getId() {
        return id;
    }

    public String getSessionId() {
        return sessionId;
    }

    public String getKind() {
        return kind;
    }

    public String getToolName() {
        return toolName;
    }

    public String getPayloadJson() {
        return payloadJson;
    }
}
