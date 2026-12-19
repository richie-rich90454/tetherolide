package com.tetherolide.mcp;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Small JSON helpers for MCP messages; no databind dependency. */
public final class McpJson {

    private McpJson() {
    }

    public static String quote(String value) {
        if (value == null) {
            return "\"\"";
        }
        StringBuilder builder = new StringBuilder("\"");
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '"' || current == '\\') {
                builder.append('\\').append(current);
            } else if (current == '\n') {
                builder.append("\\n");
            } else if (current == '\r') {
                builder.append("\\r");
            } else if (current == '\t') {
                builder.append("\\t");
            } else {
                builder.append(current);
            }
        }
        return builder.append('"').toString();
    }

    public static String field(String json, String key) {
        if (json == null) {
            return "";
        }
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                return scanForField(parser, key);
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return "";
        }
    }

    private static String scanForField(JsonParser parser, String key) throws IOException {
        while (parser.nextToken() != null) {
            if (parser.currentToken() == JsonToken.FIELD_NAME && key.equals(parser.currentName())) {
                String text = valueText(parser);
                if (text != null) {
                    return text;
                }
            }
        }
        return "";
    }

    private static String valueText(JsonParser parser) throws IOException {
        JsonToken value = parser.nextToken();
        if (value == JsonToken.VALUE_STRING || value == JsonToken.VALUE_NUMBER_INT) {
            return parser.getText();
        }
        if (value == JsonToken.VALUE_TRUE) {
            return "true";
        }
        if (value == JsonToken.VALUE_FALSE) {
            return "false";
        }
        return null; // why: only string and boolean values are rendered
    }

    public static List<McpServerConfig> parseConfigs(String json) {
        ArrayList<McpServerConfig> result = new ArrayList<McpServerConfig>();
        if (json == null || json.length() == 0) {
            return result;
        }
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                McpServerConfig current = null;
                String fieldName = "";
                while (parser.nextToken() != null) {
                    JsonToken token = parser.currentToken();
                    if (token == JsonToken.START_OBJECT) {
                        current = new McpServerConfig();
                    } else if (token == JsonToken.FIELD_NAME) {
                        fieldName = parser.currentName();
                    } else if (token == JsonToken.VALUE_STRING && current != null) {
                        apply(current, fieldName, parser.getText());
                    } else if (token == JsonToken.VALUE_TRUE && current != null) {
                        applyBoolean(current, fieldName, true);
                    } else if (token == JsonToken.VALUE_FALSE && current != null) {
                        applyBoolean(current, fieldName, false);
                    } else if (token == JsonToken.END_OBJECT && current != null) {
                        result.add(current);
                        current = null;
                    }
                }
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return result;
        }
        return result;
    }

    private static void apply(McpServerConfig config, String fieldName, String value) {
        if ("id".equals(fieldName)) {
            config.setId(value);
        } else if ("name".equals(fieldName)) {
            config.setName(value);
        } else if ("command".equals(fieldName)) {
            config.setCommand(value);
        } else if ("arguments".equals(fieldName)) {
            config.setArguments(value);
        } else if ("protocolVersion".equals(fieldName)) {
            config.setProtocolVersion(value);
        } else if ("transport".equals(fieldName)) {
            config.setTransport(value);
        } else if ("endpoint".equals(fieldName)) {
            config.setEndpoint(value);
        } else if ("tokenReference".equals(fieldName)) {
            config.setTokenReference(value);
        }
    }

    private static void applyBoolean(McpServerConfig config, String fieldName, boolean value) {
        if ("trusted".equals(fieldName)) {
            config.setTrusted(value);
        } else if ("enabled".equals(fieldName)) {
            config.setEnabled(value);
        }
    }

    public static String serializeConfigs(List<McpServerConfig> configs) {
        StringBuilder builder = new StringBuilder("[");
        for (int index = 0; index < configs.size(); index++) {
            McpServerConfig config = configs.get(index);
            if (index > 0) {
                builder.append(',');
            }
            builder.append("{\"id\":").append(quote(config.getId()))
                .append(",\"name\":").append(quote(config.getName()))
                .append(",\"command\":").append(quote(config.getCommand()))
                .append(",\"arguments\":").append(quote(config.getArguments()))
                .append(",\"protocolVersion\":").append(quote(config.getProtocolVersion()))
                .append(",\"transport\":").append(quote(config.getTransport()))
                .append(",\"endpoint\":").append(quote(config.getEndpoint()))
                .append(",\"tokenReference\":").append(quote(config.getTokenReference()))
                .append(",\"trusted\":").append(config.isTrusted())
                .append(",\"enabled\":").append(config.isEnabled()).append('}');
        }
        return builder.append(']').toString();
    }
}
