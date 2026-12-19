package com.tetherolide.plugin;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Reads the bounded tool names a plugin declares or reports. */
final class PluginToolNames {

    private static final int MAX_TOOL_NAMES = 64;
    private static final int MAX_TOOL_NAME_CHARS = 128;
    private static final String TOOL_CAPABILITY = "tool:";

    private PluginToolNames() {
    }

    static ArrayList<String> declared(PluginManifest manifest) {
        ArrayList<String> names = new ArrayList<String>();
        List<String> capabilities = manifest.getCapabilities();
        for (int index = 0; index < capabilities.size(); index++) {
            String capability = capabilities.get(index);
            if (capability != null && capability.startsWith(TOOL_CAPABILITY)
                    && capability.length() > TOOL_CAPABILITY.length()) {
                addName(names, capability.substring(TOOL_CAPABILITY.length()));
            }
        }
        return names;
    }

    static ArrayList<String> parse(String json) {
        ArrayList<String> names = new ArrayList<String>();
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                ToolNameState state = new ToolNameState(names);
                while (parser.nextToken() != null) {
                    handleNameToken(parser, state);
                }
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return names;
        }
        return names;
    }

    static void addName(ArrayList<String> names, String name) {
        if (name != null && name.length() > 0 && name.length() <= MAX_TOOL_NAME_CHARS
                && names.size() < MAX_TOOL_NAMES && !names.contains(name)) {
            names.add(name);
        }
    }

    private static void handleNameToken(JsonParser parser, ToolNameState state)
            throws IOException {
        JsonToken token = parser.currentToken();
        if (token == JsonToken.START_ARRAY && "tools".equals(parser.currentName())) {
            state.inTools = true;
        } else if (token == JsonToken.END_ARRAY && state.inTools) {
            state.inTools = false;
        } else if (state.inTools && token == JsonToken.START_OBJECT) {
            state.objectDepth++;
        } else if (state.inTools && token == JsonToken.END_OBJECT) {
            state.objectDepth--;
        } else if (state.inTools && state.objectDepth == 1 && token == JsonToken.FIELD_NAME
                && "name".equals(parser.currentName())) {
            if (parser.nextToken() == JsonToken.VALUE_STRING) {
                addName(state.names, parser.getText());
            }
        }
    }

    /** Mutable cursor for one plugin tools JSON walk. */
    private static final class ToolNameState {

        private final ArrayList<String> names;
        private boolean inTools;
        private int objectDepth;

        private ToolNameState(ArrayList<String> namesValue) {
            this.names = namesValue;
        }
    }
}
