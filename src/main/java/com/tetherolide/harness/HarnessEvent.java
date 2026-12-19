package com.tetherolide.harness;

import com.tetherolide.mcp.McpJson;
import java.util.Locale;

/**
 * Classified harness event. The raw upstream method and payload are always
 * kept so an unknown event is never lost.
 */
public final class HarnessEvent {

    public static final String KIND_UNKNOWN = "unknown";
    public static final String KIND_SESSION = "session";
    public static final String KIND_MESSAGE = "message";
    public static final String KIND_TOOL = "tool";
    public static final String KIND_APPROVAL = "approval";
    public static final String KIND_RESULT = "result";
    public static final String KIND_ERROR = "error";

    private final String kind;
    private final String method;
    private final String payloadJson;
    private final String requestId;
    private final String toolName;
    private final String text;
    private final AcpEvent acpEvent;

    public HarnessEvent(String kindValue, String methodValue, String payloadJsonValue,
                        String requestIdValue, String toolNameValue, String textValue) {
        this(kindValue, methodValue, payloadJsonValue, requestIdValue, toolNameValue,
            textValue, null);
    }

    public HarnessEvent(String kindValue, String methodValue, String payloadJsonValue,
                        String requestIdValue, String toolNameValue, String textValue,
                        AcpEvent acpEventValue) {
        this.kind = kindValue == null ? KIND_UNKNOWN : kindValue;
        this.method = methodValue == null ? "" : methodValue;
        this.payloadJson = payloadJsonValue == null ? "{}" : payloadJsonValue;
        this.requestId = requestIdValue == null ? "" : requestIdValue;
        this.toolName = toolNameValue == null ? "" : toolNameValue;
        this.text = textValue == null ? "" : textValue;
        this.acpEvent = acpEventValue;
    }

    public static HarnessEvent from(String method, String payloadJson) {
        String safeMethod = method == null ? "" : method;
        String safePayload = payloadJson == null ? "{}" : payloadJson;
        String requestId = firstField(safePayload, "requestId", "callId", "id");
        String toolName = firstField(safePayload, "toolName", "title", "name");
        String text = firstField(safePayload, "text", "delta", "message");
        String kind = refinedKind(classify(safeMethod), safePayload);
        return new HarnessEvent(kind, safeMethod, safePayload,
            requestId, toolName, text);
    }

    private static String firstField(String json, String primary, String second, String third) {
        String value = McpJson.field(json, primary);
        if (value.length() == 0) {
            value = McpJson.field(json, second);
        }
        if (value.length() == 0) {
            value = McpJson.field(json, third);
        }
        return value;
    }

    private static String refinedKind(String kind, String payload) {
        if (KIND_APPROVAL.equals(kind) || KIND_ERROR.equals(kind)) {
            return kind;
        }
        if (containsToolCall(payload)) {
            return KIND_TOOL;
        }
        if ((KIND_MESSAGE.equals(kind) || KIND_UNKNOWN.equals(kind))
                && payload.indexOf("\"type\":\"error\"") >= 0) {
            return KIND_ERROR;
        }
        return kind;
    }

    private static boolean containsToolCall(String payload) {
        return payload.indexOf("\"tool_call\"") >= 0
            || payload.indexOf("\"toolCall\"") >= 0
            || payload.indexOf("\"type\":\"tool\"") >= 0
            || payload.indexOf("\"type\":\"commandExecution\"") >= 0
            || payload.indexOf("\"type\":\"mcpToolCall\"") >= 0
            || payload.indexOf("\"type\":\"fileChange\"") >= 0;
    }

    public static String classify(String method) {
        String lower = method == null ? "" : method.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "permission", "approval", "elicitation")) {
            return KIND_APPROVAL;
        }
        if (containsAny(lower, "error", "failed")) {
            return KIND_ERROR;
        }
        if (lower.indexOf("tool") >= 0) {
            return KIND_TOOL;
        }
        if (containsAny(lower, "completed", "result", "done", "idle")) {
            return KIND_RESULT;
        }
        if (containsAny(lower, "update", "message", "delta", "chunk")) {
            return KIND_MESSAGE;
        }
        if (lower.indexOf("session") >= 0) {
            return KIND_SESSION;
        }
        return KIND_UNKNOWN;
    }

    private static boolean containsAny(String value, String... markers) {
        for (int index = 0; index < markers.length; index++) {
            if (value.indexOf(markers[index]) >= 0) {
                return true;
            }
        }
        return false;
    }

    public String getKind() {
        return kind;
    }

    public String getMethod() {
        return method;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public String getRequestId() {
        return requestId;
    }

    public String getToolName() {
        return toolName;
    }

    public String getText() {
        return text;
    }

    /** Typed ACP view of this event, or null when the event is not from ACP. */
    public AcpEvent getAcpEvent() {
        return acpEvent;
    }

    public boolean hasAcpEvent() {
        return acpEvent != null;
    }

    public boolean isApproval() {
        return KIND_APPROVAL.equals(kind);
    }

    public boolean isError() {
        return KIND_ERROR.equals(kind);
    }
}
