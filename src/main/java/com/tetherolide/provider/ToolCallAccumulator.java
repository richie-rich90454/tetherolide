package com.tetherolide.provider;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Accumulates streamed tool call fragments into one normalized JSON object. */
final class ToolCallAccumulator {

    private String index = "0";
    private String id = "";
    private String name = "";
    private final StringBuilder arguments = new StringBuilder();

    void setIndex(String value) {
        if (value != null && value.length() > 0) {
            index = value;
        }
    }

    void setIdentity(String callId, String callName) {
        if (callId != null && callId.length() > 0) {
            id = callId;
        }
        if (callName != null && callName.length() > 0) {
            name = callName;
        }
    }

    /**
     * Applies one OpenAI tool call fragment and returns the argument fragment it
     * appended, so the caller can feed the same bytes to the structured stream
     * without parsing them a second time.
     */
    String applyOpenAiFragment(Map<String, String> fragment) throws IOException {
        setIndex(fragment.get("index"));
        setIdentity(fragment.get("id"), null);
        String appended = "";
        String function = fragment.get("function");
        if (function != null && function.startsWith("{")) {
            Map<String, String> fields = Json.object(function);
            setIdentity(null, fields.get("name"));
            appended = fields.get("arguments");
            appendJson(appended);
        }
        return appended == null ? "" : appended;
    }

    String getName() {
        return name;
    }

    void appendJson(String fragment) {
        if (fragment != null && fragment.length() > 0) {
            arguments.append(fragment);
        }
    }

    String toJson() {
        Map<String, String> fields = new HashMap<String, String>();
        fields.put("index", index);
        fields.put("id", id);
        fields.put("name", name);
        fields.put("arguments", arguments.toString());
        return Json.stringify(fields);
    }
}
