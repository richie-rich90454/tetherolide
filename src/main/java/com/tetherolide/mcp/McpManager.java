package com.tetherolide.mcp;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.tool.ToolRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Connects configured MCP servers and registers their tools. */
public class McpManager {

    private final Path configPath;
    private final ToolRegistry registry;
    private final ArrayList<McpClient> clients = new ArrayList<McpClient>();

    public McpManager(Path configPathValue, ToolRegistry registryValue) {
        this.configPath = configPathValue;
        this.registry = registryValue;
    }

    public List<McpClient> clients() {
        return clients;
    }

    public int start() {
        if (!Files.exists(configPath)) {
            return 0;
        }
        String json = "";
        try {
            json = new String(Files.readAllBytes(configPath), StandardCharsets.UTF_8);
        } catch (IOException error) {
            return 0;
        }
        List<McpServerConfig> configs = McpJson.parseConfigs(json);
        int registered = 0;
        for (int index = 0; index < configs.size(); index++) {
            McpServerConfig config = configs.get(index);
            if (!config.isEnabled() || config.getCommand().length() == 0) {
                continue;
            }
            McpClient client = new McpClient(config);
            try {
                client.connect();
                clients.add(client);
                String listing = client.request("tools/list", "{}", 15);
                List<McpToolInfo> tools = parseTools(listing);
                for (int position = 0; position < tools.size(); position++) {
                    registry.register(new McpToolAdapter(client, tools.get(position),
                        config.isTrusted()));
                    registered++;
                }
            } catch (Exception error) {
                client.close();
            }
        }
        return registered;
    }

    public void stop() {
        for (int index = 0; index < clients.size(); index++) {
            clients.get(index).close();
        }
        clients.clear();
    }

    private static List<McpToolInfo> parseTools(String json) {
        ArrayList<McpToolInfo> tools = new ArrayList<McpToolInfo>();
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                McpToolInfo current = null;
                String fieldName = "";
                int depth = 0;
                while (parser.nextToken() != null) {
                    JsonToken token = parser.currentToken();
                    if (token == JsonToken.START_OBJECT) {
                        depth++;
                        if (depth == 1) {
                            current = new McpToolInfo();
                        }
                    } else if (token == JsonToken.FIELD_NAME && depth == 1) {
                        fieldName = parser.getCurrentName();
                    } else if (token == JsonToken.VALUE_STRING && current != null && depth == 1) {
                        if ("name".equals(fieldName)) {
                            current.setName(parser.getText());
                        } else if ("description".equals(fieldName)) {
                            current.setDescription(parser.getText());
                        }
                    } else if (token == JsonToken.END_OBJECT) {
                        depth--;
                        if (depth == 0 && current != null && current.getName().length() > 0) {
                            tools.add(current);
                            current = null;
                        }
                    }
                }
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return tools;
        }
        return tools;
    }
}
