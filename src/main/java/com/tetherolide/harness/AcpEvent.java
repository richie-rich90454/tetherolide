package com.tetherolide.harness;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.mcp.McpClient;
import com.tetherolide.mcp.McpJson;
import com.tetherolide.policy.ErrorText;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Typed view of one Agent Client Protocol notification. Every instance keeps
 * the raw upstream payload so nothing is lost when a field is not understood.
 */
public final class AcpEvent {

    public static final String TYPE_TOOL_CALL = "tool_call";
    public static final String TYPE_TOOL_CALL_UPDATE = "tool_call_update";
    public static final String TYPE_PLAN = "plan";
    public static final String TYPE_AGENT_MESSAGE_CHUNK = "agent_message_chunk";
    public static final String TYPE_AGENT_THOUGHT_CHUNK = "agent_thought_chunk";
    public static final String TYPE_USER_MESSAGE_CHUNK = "user_message_chunk";
    public static final String TYPE_USAGE_UPDATE = "usage_update";
    public static final String TYPE_PERMISSION = "permission";
    public static final String TYPE_ERROR = "error";
    public static final String TYPE_UNKNOWN = "unknown";

    public static final String ERROR_KIND_AUTH = "auth";
    public static final String ERROR_KIND_RATE_LIMIT = "rate_limit";
    public static final String ERROR_KIND_INVALID_REQUEST = "invalid_request";
    public static final String ERROR_KIND_METHOD_NOT_FOUND = "method_not_found";
    public static final String ERROR_KIND_INTERNAL = "internal";
    public static final String ERROR_KIND_TIMEOUT = "timeout";
    public static final String ERROR_KIND_TRANSPORT = "transport";
    public static final String ERROR_KIND_UNKNOWN = "unknown";

    private static final int MAX_ERROR_MESSAGE_CHARS = 512;

    private String type = TYPE_UNKNOWN;
    private String rawPayload = "{}";
    private String title = "";
    private String toolKind = "";
    private String status = "";
    private String toolCallId = "";
    private List<String> locations = new ArrayList<String>();
    private List<String> planEntries = new ArrayList<String>();
    private String text = "";
    private String usageJson = "";
    private String errorKind = "";
    private String errorCode = "";
    private String errorMessage = "";

    public AcpEvent() {
    }

    /** Parses a notification method and its raw params JSON. */
    public static AcpEvent fromNotification(String method, String paramsJson) {
        AcpEvent event = new AcpEvent();
        String raw = paramsJson == null ? "{}" : paramsJson;
        event.rawPayload = raw;
        String update = McpClient.extractRaw(raw, "update");
        String sessionUpdate = McpJson.field(update, "sessionUpdate");
        String error = McpClient.extractRaw(raw, "error");
        boolean hasError = error.length() > 0 && !"{}".equals(error);
        if (sessionUpdate.length() == 0) {
            if (hasError) {
                event.fillError(error);
            } else if (isPermissionMethod(method)) {
                event.type = TYPE_PERMISSION;
            } else if (contains(method, "error") || contains(method, "failed")) {
                event.type = TYPE_ERROR;
                String rawMessage = McpJson.field(raw, "message");
                event.errorMessage = safeMessage(rawMessage);
                event.errorKind = errorKind("", rawMessage);
            }
            return event;
        }
        event.type = sessionUpdate;
        event.toolCallId = McpJson.field(update, "toolCallId");
        event.title = McpJson.field(update, "title");
        event.toolKind = McpJson.field(update, "kind");
        event.status = McpJson.field(update, "status");
        event.text = McpJson.field(update, "text");
        event.locations = stringValues(McpClient.extractRaw(update, "locations"), "path");
        if (event.locations.isEmpty()) {
            event.locations = stringValues(McpClient.extractRaw(update, "locations"), "uri");
        }
        event.planEntries = stringValues(McpClient.extractRaw(update, "entries"), "content");
        if (TYPE_USAGE_UPDATE.equals(event.type)) {
            event.usageJson = update;
        }
        String updateError = McpClient.extractRaw(update, "error");
        if (updateError.length() > 0 && !"{}".equals(updateError)) {
            event.fillError(updateError);
        } else if (hasError) {
            event.fillError(error);
        }
        return event;
    }

    /** Builds a typed error when a JSON-RPC request itself fails. */
    public static AcpEvent fromTransportError(String message) {
        AcpEvent event = new AcpEvent();
        event.type = TYPE_ERROR;
        event.rawPayload = "{}";
        event.errorKind = errorKind("", message);
        event.errorMessage = safeMessage(message);
        return event;
    }

    private void fillError(String errorJson) {
        type = TYPE_ERROR;
        errorCode = McpJson.field(errorJson, "code");
        String rawMessage = McpJson.field(errorJson, "message");
        errorKind = errorKind(errorCode, rawMessage);
        errorMessage = safeMessage(rawMessage);
    }

    private static boolean isPermissionMethod(String method) {
        return contains(method, "permission") || contains(method, "approval");
    }

    private static boolean contains(String value, String marker) {
        if (value == null) {
            return false;
        }
        return value.toLowerCase(Locale.ROOT).indexOf(marker) >= 0;
    }

    /** Keeps untrusted error text only when it cannot carry a credential. */
    private static String safeMessage(String message) {
        String safe = ErrorText.safe(message, "ACP error");
        if (safe.length() > MAX_ERROR_MESSAGE_CHARS) {
            safe = safe.substring(0, MAX_ERROR_MESSAGE_CHARS);
        }
        return safe;
    }

    /** Maps a JSON-RPC or ACP error onto a stable kind, never the raw text. */
    public static String errorKind(String code, String message) {
        String lower = message == null ? "" : message.toLowerCase(Locale.ROOT);
        String kind = errorKindFromMessage(lower);
        if (!ERROR_KIND_UNKNOWN.equals(kind)) {
            return kind;
        }
        return errorKindFromCode(code);
    }

    private static String errorKindFromMessage(String lower) {
        if (containsAny(lower, "unauthorized", "forbidden", "authentication",
                "authorization", "permission denied")) {
            return ERROR_KIND_AUTH;
        }
        if (containsAny(lower, "rate limit", "too many")) {
            return ERROR_KIND_RATE_LIMIT;
        }
        if (containsAny(lower, "timeout", "timed out")) {
            return ERROR_KIND_TIMEOUT;
        }
        if (containsAny(lower, "disconnect", "transport", "not connected")) {
            return ERROR_KIND_TRANSPORT;
        }
        return ERROR_KIND_UNKNOWN;
    }

    private static String errorKindFromCode(String code) {
        if ("-32601".equals(code)) {
            return ERROR_KIND_METHOD_NOT_FOUND;
        }
        if ("-32600".equals(code) || "-32602".equals(code)) {
            return ERROR_KIND_INVALID_REQUEST;
        }
        if ("-32603".equals(code)) {
            return ERROR_KIND_INTERNAL;
        }
        return ERROR_KIND_UNKNOWN;
    }

    private static boolean containsAny(String value, String... markers) {
        for (int index = 0; index < markers.length; index++) {
            if (value.indexOf(markers[index]) >= 0) {
                return true;
            }
        }
        return false;
    }

    /** String values of a key found anywhere in a JSON array or object. */
    private static List<String> stringValues(String json, String key) {
        ArrayList<String> values = new ArrayList<String>();
        if (json == null || json.length() == 0 || "{}".equals(json)) {
            return values;
        }
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                String field = "";
                while (parser.nextToken() != null) {
                    JsonToken token = parser.currentToken();
                    if (token == JsonToken.FIELD_NAME) {
                        field = parser.currentName();
                    } else if (token == JsonToken.VALUE_STRING && key.equals(field)) {
                        values.add(parser.getText());
                    }
                }
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return values;
        }
        return values;
    }

    public String getType() {
        return type;
    }

    public String getRawPayload() {
        return rawPayload;
    }

    public String getTitle() {
        return title;
    }

    public String getToolKind() {
        return toolKind;
    }

    public String getStatus() {
        return status;
    }

    public String getToolCallId() {
        return toolCallId;
    }

    public List<String> getLocations() {
        return new ArrayList<String>(locations);
    }

    public List<String> getPlanEntries() {
        return new ArrayList<String>(planEntries);
    }

    public String getText() {
        return text;
    }

    public String getUsageJson() {
        return usageJson;
    }

    public String getUsageUsed() {
        return McpJson.field(usageJson, "used");
    }

    public String getUsageSize() {
        return McpJson.field(usageJson, "size");
    }

    public String getInputTokens() {
        return McpJson.field(usageJson, "inputTokens");
    }

    public String getOutputTokens() {
        return McpJson.field(usageJson, "outputTokens");
    }

    public String getTotalTokens() {
        String total = McpJson.field(usageJson, "totalTokens");
        if (total.length() == 0) {
            total = McpJson.field(usageJson, "used");
        }
        return total;
    }

    public String getErrorKind() {
        return errorKind;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public boolean isToolCall() {
        return TYPE_TOOL_CALL.equals(type);
    }

    public boolean isToolCallUpdate() {
        return TYPE_TOOL_CALL_UPDATE.equals(type);
    }

    public boolean isPlan() {
        return TYPE_PLAN.equals(type);
    }

    public boolean isMessageChunk() {
        return TYPE_AGENT_MESSAGE_CHUNK.equals(type)
            || TYPE_AGENT_THOUGHT_CHUNK.equals(type)
            || TYPE_USER_MESSAGE_CHUNK.equals(type);
    }

    public boolean isUsageUpdate() {
        return TYPE_USAGE_UPDATE.equals(type);
    }

    public boolean isPermission() {
        return TYPE_PERMISSION.equals(type);
    }

    public boolean isError() {
        return TYPE_ERROR.equals(type);
    }
}
