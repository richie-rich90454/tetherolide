package com.tetherolide.conversation;

import com.fasterxml.jackson.core.JsonGenerator;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.provider.Json;
import com.tetherolide.provider.RequestMessage;
import com.tetherolide.provider.ToolCall;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Versioned typed content for native tool calls and their results in chat history. */
public final class ToolMessageContent {

    private static final int VERSION = 1;

    private ToolMessageContent() {
    }

    public static String calls(List<ToolCall> calls) throws IOException {
        return calls(calls, "");
    }

    public static String calls(List<ToolCall> calls, String text) throws IOException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartObject();
            generator.writeNumberField("version", VERSION);
            if (text != null && text.length() > 0) {
                generator.writeStringField("text", text);
            }
            generator.writeArrayFieldStart("parts");
            for (int index = 0; index < calls.size(); index++) {
                ToolCall call = calls.get(index);
                generator.writeStartObject();
                generator.writeStringField("type", "tool_call");
                generator.writeStringField("id", call.getId());
                generator.writeStringField("name", call.getName());
                generator.writeStringField("arguments", call.getArguments());
                generator.writeEndObject();
            }
            generator.writeEndArray();
            generator.writeEndObject();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    public static String result(ToolCall call, String value, boolean error) throws IOException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = Json.factory().createGenerator(output);
        try {
            generator.writeStartObject();
            generator.writeNumberField("version", VERSION);
            generator.writeArrayFieldStart("parts");
            generator.writeStartObject();
            generator.writeStringField("type", "tool_result");
            generator.writeStringField("callId", call.getId());
            generator.writeStringField("name", call.getName());
            generator.writeStringField("content", value == null ? "" : value);
            generator.writeBooleanField("error", error);
            generator.writeEndObject();
            generator.writeEndArray();
            generator.writeEndObject();
        } finally {
            generator.close();
        }
        return output.toString();
    }

    public static List<Part> parse(String contentJson) throws IOException {
        String version = Json.field(contentJson, "version");
        if (version.length() > 0 && Json.number(version, -1L) != VERSION) {
            throw new IOException("Unsupported typed chat content version");
        }
        String text = Json.field(contentJson, "text");
        String partsJson = Json.field(contentJson, "parts");
        if (partsJson.length() == 0) {
            return text.length() == 0 ? Collections.<Part>emptyList()
                : Collections.singletonList(new Part("text", "", "", "", text, false));
        }
        List<String> encodedParts = Json.elements(partsJson);
        ArrayList<Part> parts = new ArrayList<Part>(encodedParts.size());
        if (text.length() > 0) {
            parts.add(new Part("text", "", "", "", text, false));
        }
        for (int index = 0; index < encodedParts.size(); index++) {
            Map<String, String> fields = Json.object(encodedParts.get(index));
            String type = value(fields.get("type"));
            if ("tool_call".equals(type)) {
                parts.add(new Part(type, value(fields.get("id")), value(fields.get("name")),
                    value(fields.get("arguments")), "", false));
            } else if ("tool_result".equals(type)) {
                parts.add(new Part(type, value(fields.get("callId")),
                    value(fields.get("name")), "", value(fields.get("content")),
                    Json.bool(fields.get("error"))));
            }
        }
        return parts;
    }

    public static RequestMessage toRequestMessage(ChatMessage message) throws IOException {
        RequestMessage request = new RequestMessage(message.getRole(), message.getText());
        List<Part> parts = parse(message.getContentJson());
        for (int index = 0; index < parts.size(); index++) {
            Part part = parts.get(index);
            if ("text".equals(part.getType())) {
                request.setContent(part.getContent());
            } else if ("tool_call".equals(part.getType())) {
                request.getToolCalls().add(new ToolCall(part.getCallId(), part.getName(),
                    part.getArguments()));
            } else if ("tool_result".equals(part.getType())) {
                request.setContent(part.getContent());
                request.setToolCallId(part.getCallId());
                request.setToolName(part.getName());
                request.setToolError(part.isError());
            }
        }
        return request;
    }

    public static String summary(Part part) {
        if ("tool_call".equals(part.type)) {
            return "Requested " + part.name;
        }
        String state = part.error ? "Tool failed: " : "Completed ";
        return state + part.name + " (" + part.content.length() + " result characters)";
    }

    private static String value(String text) {
        return text == null ? "" : text;
    }

    public static final class Part {

        private final String type;
        private final String callId;
        private final String name;
        private final String arguments;
        private final String content;
        private final boolean error;

        private Part(String typeValue, String callIdValue, String nameValue,
                     String argumentsValue, String contentValue, boolean errorValue) {
            this.type = typeValue;
            this.callId = callIdValue;
            this.name = nameValue;
            this.arguments = argumentsValue;
            this.content = contentValue;
            this.error = errorValue;
        }

        public String getType() {
            return type;
        }

        public String getCallId() {
            return callId;
        }

        public String getName() {
            return name;
        }

        public String getArguments() {
            return arguments;
        }

        public String getContent() {
            return content;
        }

        public boolean isError() {
            return error;
        }
    }
}
