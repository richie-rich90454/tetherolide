package com.tetherolide.provider;

import com.tetherolide.domain.Ids;
import java.io.IOException;
import java.util.Map;

/** Validates and reads the normalized tool-call fragment emitted by provider adapters. */
public final class ToolCallParser {

    private static final int MAX_NAME_LENGTH = 160;
    private static final int MAX_ARGUMENT_LENGTH = 65536;

    private ToolCallParser() {
    }

    public static ToolCall parse(String json) throws IOException {
        Map<String, String> fields = Json.object(json);
        String name = value(fields.get("name"));
        String arguments = fields.get("arguments");
        String id = value(fields.get("id"));
        if (name.length() == 0 || name.length() > MAX_NAME_LENGTH) {
            throw new IOException("Tool call has an invalid name");
        }
        if (arguments == null || arguments.length() == 0) {
            arguments = "{}";
        }
        if (arguments.length() > MAX_ARGUMENT_LENGTH) {
            throw new IOException("Tool arguments exceed the allowed size");
        }
        Json.object(arguments);
        if (id.length() == 0) {
            id = Ids.text(Ids.newId());
        }
        if (id.length() > MAX_NAME_LENGTH) {
            throw new IOException("Tool call has an invalid identifier");
        }
        return new ToolCall(id, name, arguments);
    }

    private static String value(String text) {
        return text == null ? "" : text.trim();
    }
}
