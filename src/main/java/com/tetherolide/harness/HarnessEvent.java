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
        String requestId = McpJson.field(safePayload, "requestId");
        if (requestId.length() == 0) {
            requestId = McpJson.field(safePayload, "callId");
        }
        if (requestId.length() == 0) {
            requestId = McpJson.field(safePayload, "id");
        }
        String toolName = McpJson.field(safePayload, "toolName");
        if (toolName.length() == 0) {
            toolName = McpJson.field(safePayload, "title");
        }
        if (toolName.length() == 0) {
            toolName = McpJson.field(safePayload, "name");
        }
        String text = McpJson.field(safePayload, "text");
        if (text.length() == 0) {
            text = McpJson.field(safePayload, "delta");
        }
        if (text.length() == 0) {
            text = McpJson.field(safePayload, "message");
        }
        String kind = classify(safeMethod);
        if (!KIND_APPROVAL.equals(kind) && !KIND_ERROR.equals(kind)) {
            if (safePayload.indexOf("\"tool_call\"") >= 0
                    || safePayload.indexOf("\"toolCall\"") >= 0
                    || safePayload.indexOf("\"type\":\"tool\"") >= 0
                    || safePayload.indexOf("\"type\":\"commandExecution\"") >= 0
                    || safePayload.indexOf("\"type\":\"mcpToolCall\"") >= 0
                    || safePayload.indexOf("\"type\":\"fileChange\"") >= 0) {
                kind = KIND_TOOL;
            } else if (KIND_MESSAGE.equals(kind) || KIND_UNKNOWN.equals(kind)) {
                if (safePayload.indexOf("\"type\":\"error\"") >= 0) {
                    kind = KIND_ERROR;
                }
            }
        }
        return new HarnessEvent(kind, safeMethod, safePayload,
            requestId, toolName, text);
    }

    public static String classify(String method) {
        String lower = method == null ? "" : method.toLowerCase(Locale.ROOT);
        if (lower.indexOf("permission") >= 0 || lower.indexOf("approval") >= 0
                || lower.indexOf("elicitation") >= 0) {
            return KIND_APPROVAL;
        }
        if (lower.indexOf("error") >= 0 || lower.indexOf("failed") >= 0) {
            return KIND_ERROR;
        }
        if (lower.indexOf("tool") >= 0) {
            return KIND_TOOL;
        }
        if (lower.indexOf("completed") >= 0 || lower.indexOf("result") >= 0
                || lower.indexOf("done") >= 0 || lower.indexOf("idle") >= 0) {
            return KIND_RESULT;
        }
        if (lower.indexOf("update") >= 0 || lower.indexOf("message") >= 0
                || lower.indexOf("delta") >= 0 || lower.indexOf("chunk") >= 0) {
            return KIND_MESSAGE;
        }
        if (lower.indexOf("session") >= 0) {
            return KIND_SESSION;
        }
        return KIND_UNKNOWN;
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
