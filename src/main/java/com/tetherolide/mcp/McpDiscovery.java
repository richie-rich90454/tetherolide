package com.tetherolide.mcp;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded parsing of MCP resource, template and prompt listings. */
public final class McpDiscovery {

    /** Hard cap on entries kept from any listing, across all pages. */
    public static final int MAX_LIST_ITEMS = 256;
    private static final int MAX_TEXT_CHARS = 2048;

    private McpDiscovery() {
    }

    public static List<McpResourceInfo> parseResources(String json) {
        List<Map<String, String>> entries =
            readObjects(json, "resources", MAX_LIST_ITEMS, "");
        ArrayList<McpResourceInfo> result = new ArrayList<McpResourceInfo>();
        for (int index = 0; index < entries.size(); index++) {
            Map<String, String> entry = entries.get(index);
            McpResourceInfo info = new McpResourceInfo();
            info.setUri(text(entry, "uri"));
            info.setName(text(entry, "name"));
            info.setDescription(text(entry, "description"));
            info.setMimeType(text(entry, "mimeType"));
            if (info.getUri().length() > 0) {
                result.add(info);
            }
        }
        return result;
    }

    public static List<McpResourceTemplateInfo> parseTemplates(String json) {
        List<Map<String, String>> entries =
            readObjects(json, "resourceTemplates", MAX_LIST_ITEMS, "");
        ArrayList<McpResourceTemplateInfo> result = new ArrayList<McpResourceTemplateInfo>();
        for (int index = 0; index < entries.size(); index++) {
            Map<String, String> entry = entries.get(index);
            McpResourceTemplateInfo info = new McpResourceTemplateInfo();
            info.setUriTemplate(text(entry, "uriTemplate"));
            info.setName(text(entry, "name"));
            info.setDescription(text(entry, "description"));
            info.setMimeType(text(entry, "mimeType"));
            if (info.getUriTemplate().length() > 0) {
                result.add(info);
            }
        }
        return result;
    }

    public static List<McpPromptInfo> parsePrompts(String json) {
        List<Map<String, String>> entries =
            readObjects(json, "prompts", MAX_LIST_ITEMS, "arguments");
        ArrayList<McpPromptInfo> result = new ArrayList<McpPromptInfo>();
        for (int index = 0; index < entries.size(); index++) {
            Map<String, String> entry = entries.get(index);
            McpPromptInfo info = new McpPromptInfo();
            info.setName(text(entry, "name"));
            info.setDescription(text(entry, "description"));
            String arguments = entry.get("argumentsJson");
            if (arguments != null && arguments.length() > 0) {
                info.setArgumentsJson(arguments);
            }
            if (info.getName().length() > 0) {
                result.add(info);
            }
        }
        return result;
    }

    /**
     * Reads the objects of one top-level array. Nested objects and arrays are
     * skipped; when {@code capturedField} matches a field at the entry level its
     * full structure is preserved as {@code <field>Json}.
     */
    static List<Map<String, String>> readObjects(String json, String arrayName,
            int maxItems, String capturedField) {
        ArrayList<Map<String, String>> result = new ArrayList<Map<String, String>>();
        if (json == null || json.length() == 0 || maxItems <= 0) {
            return result;
        }
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                String fieldName = "";
                boolean inArray = false;
                int arrayDepth = 0;
                int objectDepth = 0;
                Map<String, String> current = null;
                while (parser.nextToken() != null) {
                    JsonToken token = parser.currentToken();
                    if (token == JsonToken.FIELD_NAME) {
                        fieldName = parser.currentName();
                        if (inArray && objectDepth == 1 && current != null
                                && capturedField.length() > 0
                                && capturedField.equals(fieldName)) {
                            JsonToken value = parser.nextToken();
                            current.put(capturedField + "Json",
                                McpManager.readSchema(parser, value));
                            fieldName = "";
                        }
                    } else if (token == JsonToken.START_ARRAY) {
                        if (inArray) {
                            arrayDepth++;
                        } else if (arrayName.equals(fieldName)) {
                            inArray = true;
                            arrayDepth = 1;
                        }
                        fieldName = "";
                    } else if (token == JsonToken.END_ARRAY) {
                        if (inArray) {
                            arrayDepth--;
                            if (arrayDepth <= 0) {
                                inArray = false;
                            }
                        }
                        fieldName = "";
                    } else if (inArray && token == JsonToken.START_OBJECT) {
                        objectDepth++;
                        if (objectDepth == 1) {
                            current = new LinkedHashMap<String, String>();
                        }
                    } else if (inArray && token == JsonToken.END_OBJECT) {
                        if (objectDepth == 1 && current != null) {
                            result.add(current);
                            current = null;
                            if (result.size() >= maxItems) {
                                break;
                            }
                        }
                        objectDepth--;
                    } else if (inArray && objectDepth == 1 && current != null
                            && token == JsonToken.VALUE_STRING) {
                        current.put(fieldName, parser.getText());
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

    private static String text(Map<String, String> entry, String key) {
        String value = entry.get(key);
        if (value == null) {
            return "";
        }
        if (value.length() > MAX_TEXT_CHARS) {
            return value.substring(0, MAX_TEXT_CHARS);
        }
        return value;
    }
}
