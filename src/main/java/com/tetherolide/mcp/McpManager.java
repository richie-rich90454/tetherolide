package com.tetherolide.mcp;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.mcp.http.EmptyTokenSource;
import com.tetherolide.mcp.http.HttpMcpClient;
import com.tetherolide.mcp.http.HttpMcpConfig;
import com.tetherolide.mcp.http.TokenSource;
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
    private final TokenSource tokenSource;
    private final ArrayList<McpConnection> connections = new ArrayList<McpConnection>();

    public McpManager(Path configPathValue, ToolRegistry registryValue) {
        this(configPathValue, registryValue, new EmptyTokenSource());
    }

    public McpManager(Path configPathValue, ToolRegistry registryValue, TokenSource sourceValue) {
        this.configPath = configPathValue;
        this.registry = registryValue;
        // An absent source must never borrow credentials from the ambient environment.
        if (sourceValue == null) {
            this.tokenSource = new EmptyTokenSource();
        } else {
            this.tokenSource = sourceValue;
        }
    }

    public List<McpConnection> clients() {
        return connections;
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
            if (!config.isEnabled()) {
                continue;
            }
            if ("http".equals(config.getTransport()) || "sse".equals(config.getTransport())) {
                registered += startHttp(config);
            } else if (config.getCommand().length() > 0) {
                registered += startStdio(config);
            }
        }
        return registered;
    }

    public void stop() {
        for (int index = 0; index < connections.size(); index++) {
            connections.get(index).close();
        }
        connections.clear();
    }

    private int startStdio(McpServerConfig config) {
        McpClient client = new McpClient(config);
        try {
            client.connect();
            connections.add(client);
            String listing = client.request("tools/list", "{}", 15);
            List<McpToolInfo> tools = parseTools(listing);
            int registered = 0;
            for (int position = 0; position < tools.size(); position++) {
                registry.register(new McpToolAdapter(client, tools.get(position),
                    config.isTrusted()));
                registered++;
            }
            return registered;
        } catch (Exception error) {
            client.close();
            return 0;
        }
    }

    private int startHttp(McpServerConfig config) {
        if (config.getEndpoint().length() == 0) {
            return 0;
        }
        HttpMcpConfig httpConfig = new HttpMcpConfig();
        httpConfig.setEndpoint(config.getEndpoint());
        httpConfig.setTokenReference(config.getTokenReference());
        httpConfig.setProtocolVersion(config.getProtocolVersion());
        httpConfig.setTrusted(config.isTrusted());
        httpConfig.setEnabled(config.isEnabled());
        HttpMcpClient client = new HttpMcpClient(httpConfig, tokenSource);
        try {
            client.connect();
            client.initialize();
            connections.add(client);
            List<McpToolInfo> tools = parseTools(client.listTools());
            // Untrusted servers may be discovered but never expose tools.
            if (!config.isTrusted()) {
                return 0;
            }
            int registered = 0;
            for (int position = 0; position < tools.size(); position++) {
                registry.register(new HttpMcpToolAdapter(client, tools.get(position), true));
                registered++;
            }
            return registered;
        } catch (Exception error) {
            client.close();
            return 0;
        }
    }

    private static List<McpToolInfo> parseTools(String json) {
        ArrayList<McpToolInfo> tools = new ArrayList<McpToolInfo>();
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                McpToolInfo current = null;
                String fieldName = "";
                boolean inToolsArray = false;
                int objectDepth = 0;
                while (parser.nextToken() != null) {
                    JsonToken token = parser.currentToken();
                    if (token == JsonToken.START_ARRAY) {
                        inToolsArray = true;
                    } else if (token == JsonToken.END_ARRAY) {
                        inToolsArray = false;
                    } else if (token == JsonToken.START_OBJECT && inToolsArray) {
                        objectDepth++;
                        if (objectDepth == 1) {
                            current = new McpToolInfo();
                        }
                    } else if (token == JsonToken.END_OBJECT && inToolsArray && objectDepth > 0) {
                        if (objectDepth == 1 && current != null
                                && current.getName().length() > 0) {
                            tools.add(current);
                            current = null;
                        }
                        objectDepth--;
                    } else if (token == JsonToken.FIELD_NAME) {
                        fieldName = parser.getCurrentName();
                    } else if (token == JsonToken.VALUE_STRING && current != null
                            && objectDepth == 1) {
                        if ("name".equals(fieldName)) {
                            current.setName(parser.getText());
                        } else if ("description".equals(fieldName)) {
                            current.setDescription(parser.getText());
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
