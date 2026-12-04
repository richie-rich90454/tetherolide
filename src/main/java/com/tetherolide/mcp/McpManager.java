package com.tetherolide.mcp;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.mcp.http.EmptyTokenSource;
import com.tetherolide.mcp.http.HttpMcpClient;
import com.tetherolide.mcp.http.HttpMcpConfig;
import com.tetherolide.mcp.http.TokenSource;
import com.tetherolide.policy.ErrorText;
import com.tetherolide.tool.ToolRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Connects configured MCP servers and registers their tools. */
public final class McpManager {

    private static final int MAX_SERVERS = 64;
    private static final int MAX_CONFIG_CHARS = 8192;
    private static final int MAX_FIELD_CHARS = 512;
    private static final int MAX_ID_CHARS = 64;

    private final Path configPath;
    private final ToolRegistry registry;
    private final TokenSource tokenSource;
    private final ArrayList<McpConnection> connections = new ArrayList<McpConnection>();
    private final Map<String, McpConnection> byId = new HashMap<String, McpConnection>();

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
        List<McpServerConfig> configs = readConfigs();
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
        byId.clear();
    }

    /** Returns a fresh copy of the saved configurations, never a secret value. */
    public List<McpServerConfig> configs() {
        return readConfigs();
    }

    /** Validates, then inserts or replaces one server by id and persists the file. */
    public void addOrUpdate(McpServerConfig value) throws IOException {
        McpServerConfig config = validatedCopy(value);
        ArrayList<McpServerConfig> current = readConfigs();
        int position = findIndex(current, config.getId());
        if (position >= 0) {
            current.set(position, config);
        } else {
            if (current.size() >= MAX_SERVERS) {
                throw new IOException("MCP server limit reached");
            }
            current.add(config);
        }
        writeConfigs(current);
    }

    /** Removes one saved server and closes its live connection, if any. */
    public boolean remove(String id) {
        if (id == null || id.length() == 0) {
            return false;
        }
        ArrayList<McpServerConfig> current = readConfigs();
        int position = findIndex(current, id);
        if (position >= 0) {
            current.remove(position);
            try {
                writeConfigs(current);
            } catch (IOException error) {
                return false;
            }
        }
        McpConnection connection;
        synchronized (byId) {
            connection = byId.remove(id);
        }
        if (connection != null) {
            connection.close();
            synchronized (connections) {
                connections.remove(connection);
            }
        }
        return position >= 0;
    }

    /** Opens a short-lived connection to check reachability; nothing is saved or enabled. */
    public String test(McpServerConfig value) throws IOException {
        McpServerConfig config = validatedCopy(value);
        McpConnection connection = null;
        try {
            int count = 0;
            if ("http".equals(config.getTransport()) || "sse".equals(config.getTransport())) {
                HttpMcpClient client = new HttpMcpClient(httpConfig(config), tokenSource);
                connection = client;
                client.connect();
                client.initialize();
                count = parseTools(client.listTools()).size();
            } else {
                McpClient client = new McpClient(config);
                connection = client;
                client.connect();
                count = parseTools(client.request("tools/list", "{}", 15)).size();
            }
            return "Reachable; " + count + " tool(s) advertised. Nothing was saved or enabled.";
        } catch (Exception error) {
            throw new IOException("Connectivity test failed: "
                + ErrorText.safe(error.getMessage(), "server error"));
        } finally {
            if (connection != null) {
                connection.close();
            }
        }
    }

    private ArrayList<McpServerConfig> readConfigs() {
        if (!Files.exists(configPath)) {
            return new ArrayList<McpServerConfig>();
        }
        try {
            if (Files.size(configPath) > MAX_CONFIG_CHARS) {
                return new ArrayList<McpServerConfig>();
            }
            String json = new String(Files.readAllBytes(configPath), StandardCharsets.UTF_8);
            return new ArrayList<McpServerConfig>(McpJson.parseConfigs(json));
        } catch (IOException error) {
            return new ArrayList<McpServerConfig>();
        }
    }

    private void writeConfigs(ArrayList<McpServerConfig> configs) throws IOException {
        String json = McpJson.serializeConfigs(configs);
        if (json.length() > MAX_CONFIG_CHARS) {
            throw new IOException("MCP configuration exceeds the size limit");
        }
        Files.write(configPath, json.getBytes(StandardCharsets.UTF_8));
    }

    private static int findIndex(List<McpServerConfig> configs, String id) {
        for (int index = 0; index < configs.size(); index++) {
            if (id.equals(configs.get(index).getId())) {
                return index;
            }
        }
        return -1;
    }

    private static McpServerConfig validatedCopy(McpServerConfig value) throws IOException {
        if (value == null) {
            throw new IOException("MCP server configuration is required");
        }
        McpServerConfig copy = copy(value);
        String id = text(copy.getId());
        if (id.length() == 0 || id.length() > MAX_ID_CHARS || !safeId(id)) {
            throw new IOException("Server id must use 1-" + MAX_ID_CHARS
                + " letters, digits, '-' or '_'");
        }
        copy.setId(id);
        String transport = copy.getTransport();
        boolean remote = "http".equals(transport) || "sse".equals(transport);
        if (!remote && !"stdio".equals(transport)) {
            throw new IOException("Transport must be stdio, http or sse");
        }
        String command = text(copy.getCommand());
        String endpoint = text(copy.getEndpoint());
        if (remote && endpoint.length() == 0) {
            throw new IOException("An endpoint is required for " + transport + " transport");
        }
        if (!remote && command.length() == 0) {
            throw new IOException("A command is required for stdio transport");
        }
        copy.setCommand(command);
        copy.setEndpoint(endpoint);
        copy.setName(bounded(text(copy.getName()), "name"));
        copy.setArguments(bounded(text(copy.getArguments()), "arguments"));
        copy.setProtocolVersion(bounded(text(copy.getProtocolVersion()), "protocol version"));
        copy.setTokenReference(bounded(text(copy.getTokenReference()), "token reference"));
        if (!copy.isTrusted()) {
            throw new IOException("Trust must be acknowledged before MCP servers are changed");
        }
        return copy;
    }

    private static McpServerConfig copy(McpServerConfig source) {
        McpServerConfig result = new McpServerConfig();
        result.setId(source.getId());
        result.setName(source.getName());
        result.setCommand(source.getCommand());
        result.setArguments(source.getArguments());
        result.setProtocolVersion(source.getProtocolVersion());
        result.setTransport(source.getTransport());
        result.setEndpoint(source.getEndpoint());
        result.setTokenReference(source.getTokenReference());
        result.setTrusted(source.isTrusted());
        result.setEnabled(source.isEnabled());
        return result;
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }

    private static String bounded(String value, String fieldName) throws IOException {
        if (value.length() > MAX_FIELD_CHARS) {
            throw new IOException("MCP server " + fieldName + " exceeds the size limit");
        }
        return value;
    }

    private static boolean safeId(String id) {
        for (int index = 0; index < id.length(); index++) {
            char current = id.charAt(index);
            boolean allowed = (current >= 'a' && current <= 'z')
                || (current >= 'A' && current <= 'Z')
                || (current >= '0' && current <= '9')
                || current == '-' || current == '_';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    private static HttpMcpConfig httpConfig(McpServerConfig config) {
        HttpMcpConfig result = new HttpMcpConfig();
        result.setEndpoint(config.getEndpoint());
        result.setTokenReference(config.getTokenReference());
        result.setProtocolVersion(config.getProtocolVersion());
        result.setTrusted(config.isTrusted());
        result.setEnabled(config.isEnabled());
        return result;
    }

    private void track(String id, McpConnection connection) {
        synchronized (byId) {
            McpConnection old = byId.put(id, connection);
            if (old != null && old != connection) {
                old.close();
                synchronized (connections) {
                    connections.remove(old);
                }
            }
        }
        synchronized (connections) {
            connections.add(connection);
        }
    }

    private int startStdio(McpServerConfig config) {
        McpClient client = new McpClient(config);
        try {
            client.connect();
            track(config.getId(), client);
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
        HttpMcpClient client = new HttpMcpClient(httpConfig(config), tokenSource);
        try {
            client.connect();
            client.initialize();
            track(config.getId(), client);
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
                        fieldName = parser.currentName();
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
