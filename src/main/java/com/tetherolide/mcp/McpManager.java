package com.tetherolide.mcp;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.mcp.http.EmptyTokenSource;
import com.tetherolide.mcp.http.HttpMcpClient;
import com.tetherolide.mcp.http.HttpMcpConfig;
import com.tetherolide.mcp.http.TokenSource;
import com.tetherolide.policy.ErrorText;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.tool.ToolResult;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Connects configured MCP servers and registers their tools, resources and prompts. */
public final class McpManager {

    private static final int MAX_SERVERS = 64;
    private static final int MAX_CONFIG_CHARS = 8192;
    private static final int MAX_FIELD_CHARS = 512;
    private static final int MAX_ID_CHARS = 64;
    private static final int MAX_INPUT_SCHEMA_CHARS = 16384;
    static final int MAX_PAGES = 16;
    static final int MAX_LIST_REPLY_CHARS = 256 * 1024;
    private static final int MAX_RESOURCE_CHARS = 256 * 1024;
    private static final int MAX_PROMPT_CHARS = 128 * 1024;
    private static final int MAX_URI_CHARS = 2048;
    private static final int MAX_PROMPT_NAME_CHARS = 128;
    private static final int MAX_PROMPT_ARGS_CHARS = 8192;
    static final int MAX_SUBSCRIPTIONS = 64;
    static final int MAX_RECONNECT_ATTEMPTS = 3;
    static final long INITIAL_BACKOFF_MS = 100L;
    static final long MAX_BACKOFF_MS = 1000L;
    private static final int REFRESH_QUEUE_CAPACITY = 64;
    private static final String FALLBACK_SCHEMA = "{\"type\":\"object\"}";

    private final Path configPath;
    private final ToolRegistry registry;
    final TokenSource tokenSource;
    private final ArrayList<McpConnection> connections = new ArrayList<McpConnection>();
    private final LinkedHashMap<String, McpServerSession> servers =
        new LinkedHashMap<String, McpServerSession>();
    private final LinkedHashMap<String, ArrayList<String>> ownedTools =
        new LinkedHashMap<String, ArrayList<String>>();
    private ThreadPoolExecutor refreshExecutor;
    private volatile String lastError = "";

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
        this.refreshExecutor = createRefreshExecutor();
    }

    public List<McpConnection> clients() {
        return connections;
    }

    /** Last configuration read problem, or an empty string when the file was usable. */
    public String getLastError() {
        return lastError;
    }

    public int start() {
        ensureRefreshExecutor();
        if (!Files.exists(configPath)) {
            lastError = "";
            return 0;
        }
        List<McpServerConfig> configs = readConfigs();
        int registered = 0;
        for (int index = 0; index < configs.size(); index++) {
            McpServerConfig config = configs.get(index);
            if (!config.isEnabled() || !hasTarget(config)) {
                continue;
            }
            McpServerSession server = new McpServerSession(this, config);
            McpServerSession previous;
            synchronized (servers) {
                previous = servers.put(config.getId(), server);
            }
            if (previous != null) {
                previous.close();
            }
            registered += server.connectAndDiscover();
        }
        return registered;
    }

    public void stop() {
        ArrayList<McpServerSession> all;
        synchronized (servers) {
            all = new ArrayList<McpServerSession>(servers.values());
            servers.clear();
        }
        for (int index = 0; index < all.size(); index++) {
            all.get(index).close();
        }
        synchronized (connections) {
            connections.clear();
        }
        synchronized (ownedTools) {
            ArrayList<String> ids = new ArrayList<String>(ownedTools.keySet());
            for (int index = 0; index < ids.size(); index++) {
                unregisterOwnedToolsLocked(ids.get(index));
            }
        }
        ThreadPoolExecutor executor;
        synchronized (this) {
            executor = refreshExecutor;
            refreshExecutor = null;
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    /** Returns a fresh copy of the saved configurations, never a secret value. */
    public List<McpServerConfig> configs() {
        return readConfigs();
    }

    /** Snapshot of every known server; never performs network work. */
    public List<McpServerStatus> servers() {
        ArrayList<McpServerStatus> result = new ArrayList<McpServerStatus>();
        ArrayList<McpServerSession> snapshot;
        synchronized (servers) {
            snapshot = new ArrayList<McpServerSession>(servers.values());
        }
        for (int index = 0; index < snapshot.size(); index++) {
            result.add(snapshot.get(index).status());
        }
        return result;
    }

    public McpServerStatus serverStatus(String id) {
        McpServerSession server = findServer(id);
        return server == null ? null : server.status();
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
        McpServerSession server;
        synchronized (servers) {
            server = servers.remove(id);
        }
        if (server != null) {
            server.close();
        }
        // why: a failed or absent live server must still leave no tools behind
        unregisterOwnedTools(id);
        return position >= 0;
    }

    /** Opens a short-lived connection to check reachability; nothing is saved or enabled. */
    public String test(McpServerConfig value) throws IOException {
        McpServerConfig config = validatedCopy(value);
        McpConnection connection = null;
        try {
            int count = 0;
            if (isRemote(config)) {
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

    /** Reads one resource through a live server, returning the raw JSON result. */
    public String readResource(String serverId, String uriValue) throws IOException {
        String uri = validateResourceUri(uriValue);
        McpServerSession server = requireServer(serverId);
        String params = "{\"uri\":" + McpJson.quote(uri) + "}";
        String result = server.request("resources/read", params, 30);
        if (result.length() > MAX_RESOURCE_CHARS) {
            throw new IOException("MCP resource response exceeds the size limit");
        }
        return result;
    }

    /** Runs one prompt through a live server, returning the raw JSON result. */
    public String runPrompt(String serverId, String nameValue, String argumentsValue)
            throws IOException {
        String name = validatePromptName(nameValue);
        String arguments = validatePromptArguments(argumentsValue);
        McpServerSession server = requireServer(serverId);
        String params = "{\"name\":" + McpJson.quote(name)
            + ",\"arguments\":" + arguments + "}";
        String result = server.request("prompts/get", params, 30);
        if (result.length() > MAX_PROMPT_CHARS) {
            throw new IOException("MCP prompt response exceeds the size limit");
        }
        return result;
    }

    /** Subscribes to updates for one resource when the server advertises support. */
    public boolean subscribe(String serverId, String uriValue) throws IOException {
        String uri = validateResourceUri(uriValue);
        return requireServer(serverId).subscribe(uri);
    }

    public boolean unsubscribe(String serverId, String uriValue) throws IOException {
        String uri = validateResourceUri(uriValue);
        return requireServer(serverId).unsubscribe(uri);
    }

    /** Explicit user-driven reconnect; resets the bounded automatic retry budget. */
    public boolean reconnect(String serverId) {
        McpServerSession server = findServer(serverId);
        if (server == null) {
            return false;
        }
        return server.reconnectNow();
    }

    /** Applies list_changed notifications immediately on the calling thread. */
    public void refreshDiscovery(String serverId) {
        McpServerSession server = findServer(serverId);
        if (server != null) {
            server.applyPendingRefreshes();
        }
    }

    /**
     * Atomically swaps one server's tools: old names are removed before new ones
     * are registered, so reconnect and refresh never leave stale entries.
     */
    void replaceOwnedTools(String serverId, ArrayList<Tool> tools) {
        synchronized (ownedTools) {
            unregisterOwnedToolsLocked(serverId);
            ArrayList<String> names = new ArrayList<String>();
            for (int index = 0; index < tools.size(); index++) {
                Tool tool = tools.get(index);
                registry.register(tool);
                names.add(tool.name());
            }
            ownedTools.put(serverId, names);
        }
    }

    int unregisterOwnedTools(String serverId) {
        synchronized (ownedTools) {
            return unregisterOwnedToolsLocked(serverId);
        }
    }

    private int unregisterOwnedToolsLocked(String serverId) {
        ArrayList<String> names = ownedTools.remove(serverId);
        if (names == null) {
            return 0;
        }
        for (int index = 0; index < names.size(); index++) {
            registry.unregister(names.get(index));
        }
        return names.size();
    }

    private McpServerSession findServer(String id) {
        if (id == null) {
            return null; // why: an absent id matches no server
        }
        synchronized (servers) {
            return servers.get(id);
        }
    }

    private McpServerSession requireServer(String id) throws IOException {
        McpServerSession server = findServer(id);
        if (server == null) {
            throw new IOException("Unknown MCP server: " + (id == null ? "" : id));
        }
        return server;
    }

    static boolean isRemote(McpServerConfig config) {
        return "http".equals(config.getTransport()) || "sse".equals(config.getTransport());
    }

    private static boolean hasTarget(McpServerConfig config) {
        if (isRemote(config)) {
            return config.getEndpoint().length() > 0;
        }
        return config.getCommand().length() > 0;
    }

    private ArrayList<McpServerConfig> readConfigs() {
        if (!Files.exists(configPath)) {
            lastError = "";
            return new ArrayList<McpServerConfig>();
        }
        try {
            if (Files.size(configPath) > MAX_CONFIG_CHARS) {
                lastError = "MCP configuration exceeds the size limit";
                return new ArrayList<McpServerConfig>();
            }
            String json = new String(Files.readAllBytes(configPath), StandardCharsets.UTF_8);
            if (json.trim().length() == 0) {
                lastError = "MCP configuration is empty";
                return new ArrayList<McpServerConfig>();
            }
            if (!isWellFormed(json)) {
                // Keep whatever entries parsed; the error makes the loss visible.
                lastError = "MCP configuration is malformed; only readable entries were loaded";
            } else {
                lastError = "";
            }
            return new ArrayList<McpServerConfig>(McpJson.parseConfigs(json));
        } catch (IOException error) {
            lastError = "MCP configuration could not be read: "
                + ErrorText.safe(error.getMessage(), "read failed");
            return new ArrayList<McpServerConfig>();
        }
    }

    private static boolean isWellFormed(String json) {
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                while (parser.nextToken() != null) {
                    // Consume the whole document so a syntax error surfaces here.
                }
                return true;
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return false;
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

    static HttpMcpConfig httpConfig(McpServerConfig config) {
        HttpMcpConfig result = new HttpMcpConfig();
        result.setEndpoint(config.getEndpoint());
        result.setTokenReference(config.getTokenReference());
        result.setProtocolVersion(config.getProtocolVersion());
        result.setTrusted(config.isTrusted());
        result.setEnabled(config.isEnabled());
        return result;
    }

    private static String validateResourceUri(String value) throws IOException {
        String uri = text(value);
        if (uri.length() == 0) {
            throw new IOException("A resource URI is required");
        }
        if (uri.length() > MAX_URI_CHARS) {
            throw new IOException("Resource URI exceeds the size limit");
        }
        for (int index = 0; index < uri.length(); index++) {
            char current = uri.charAt(index);
            if (Character.isISOControl(current) || Character.isWhitespace(current)) {
                throw new IOException(
                    "Resource URI must not contain whitespace or control characters");
            }
        }
        return uri;
    }

    private static String validatePromptName(String value) throws IOException {
        String name = text(value);
        if (name.length() == 0) {
            throw new IOException("A prompt name is required");
        }
        if (name.length() > MAX_PROMPT_NAME_CHARS) {
            throw new IOException("Prompt name exceeds the size limit");
        }
        for (int index = 0; index < name.length(); index++) {
            if (Character.isISOControl(name.charAt(index))) {
                throw new IOException("Prompt name must not contain control characters");
            }
        }
        return name;
    }

    private static String validatePromptArguments(String value) throws IOException {
        String arguments = value == null ? "" : value.trim();
        if (arguments.length() == 0) {
            return "{}";
        }
        if (arguments.length() > MAX_PROMPT_ARGS_CHARS) {
            throw new IOException("Prompt arguments exceed the size limit");
        }
        if (arguments.charAt(0) != '{'
                || arguments.charAt(arguments.length() - 1) != '}') {
            throw new IOException("Prompt arguments must be a JSON object");
        }
        return arguments;
    }

    // ---- refresh executor: one daemon thread, bounded queue, dropped on overflow ----

    private void ensureRefreshExecutor() {
        synchronized (this) {
            if (refreshExecutor == null || refreshExecutor.isShutdown()) {
                refreshExecutor = createRefreshExecutor();
            }
        }
    }

    private static ThreadPoolExecutor createRefreshExecutor() {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<Runnable>(REFRESH_QUEUE_CAPACITY),
            new RefreshThreadFactory(), new ThreadPoolExecutor.DiscardPolicy());
    }

    void scheduleRefresh(McpServerSession server) {
        ThreadPoolExecutor executor;
        synchronized (this) {
            executor = refreshExecutor;
        }
        if (executor == null) {
            return;
        }
        try {
            executor.execute(new RefreshTask(server));
        } catch (RejectedExecutionException error) {
            // Bounded queue is full: the next request applies the pending refresh.
        }
    }

    void addConnection(McpConnection connection) {
        synchronized (connections) {
            connections.add(connection);
        }
    }

    void removeConnection(McpConnection connection) {
        synchronized (connections) {
            connections.remove(connection);
        }
    }

    private static final class RefreshTask implements Runnable {

        private final McpServerSession server;

        RefreshTask(McpServerSession value) {
            this.server = value;
        }

        public void run() {
            server.applyPendingRefreshes();
        }
    }

    private static final class RefreshThreadFactory implements ThreadFactory {

        private final AtomicInteger counter = new AtomicInteger(1);

        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable,
                "tetherolide-mcp-refresh-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        }
    }

    // ---- per-server session ----


    static boolean declares(String capabilitiesJson, String name) {
        if (capabilitiesJson == null) {
            return false;
        }
        String caps = capabilitiesJson.trim();
        if (caps.length() == 0 || "{}".equals(caps)) {
            // Older revisions may omit capabilities; attempt and tolerate an error.
            return true;
        }
        return McpClient.hasTopLevelField(caps, name);
    }

    static boolean declaresSubscribe(String capabilitiesJson) {
        if (capabilitiesJson == null) {
            return false;
        }
        String caps = capabilitiesJson.trim();
        if (caps.length() == 0 || "{}".equals(caps)) {
            return false;
        }
        if (!McpClient.hasTopLevelField(caps, "resources")) {
            return false;
        }
        String resources = McpClient.extractRaw(caps, "resources");
        return McpClient.hasTopLevelField(resources, "subscribe");
    }

    static String safeError(Exception error) {
        return ErrorText.safe(error.getMessage(), "MCP server error");
    }

    /** One parsed tool entry; schema is bounded and may be empty. */
    static final class ParsedTool {

        final McpToolInfo info = new McpToolInfo();
        String inputSchema = "";
    }

    static List<ParsedTool> parseTools(String json) {
        ArrayList<ParsedTool> tools = new ArrayList<ParsedTool>();
        try {
            JsonParser parser = new JsonFactory().createParser(json);
            try {
                ToolParseState state = new ToolParseState(tools);
                while (parser.nextToken() != null) {
                    handleToolToken(parser.currentToken(), parser, state);
                }
            } finally {
                parser.close();
            }
        } catch (IOException error) {
            return tools;
        }
        return tools;
    }

    private static void handleToolToken(JsonToken token, JsonParser parser, ToolParseState state)
            throws IOException {
        if (token == JsonToken.START_ARRAY) {
            state.inToolsArray = true;
        } else if (token == JsonToken.END_ARRAY) {
            state.inToolsArray = false;
        } else if (token == JsonToken.START_OBJECT && state.inToolsArray) {
            startTool(state);
        } else if (token == JsonToken.END_OBJECT && state.inToolsArray && state.objectDepth > 0) {
            endTool(state);
        } else if (token == JsonToken.FIELD_NAME) {
            readToolField(parser, state);
        } else if (token == JsonToken.VALUE_STRING && state.current != null
                && state.objectDepth == 1) {
            if ("name".equals(state.fieldName)) {
                state.current.info.setName(parser.getText());
            } else if ("description".equals(state.fieldName)) {
                state.current.info.setDescription(parser.getText());
            }
        }
    }

    private static void startTool(ToolParseState state) {
        state.objectDepth++;
        if (state.objectDepth == 1) {
            state.current = new ParsedTool();
        }
    }

    private static void endTool(ToolParseState state) {
        if (state.objectDepth == 1 && state.current != null
                && state.current.info.getName().length() > 0) {
            if (state.tools.size() < McpDiscovery.MAX_LIST_ITEMS) {
                state.tools.add(state.current);
            }
            state.current = null;
        }
        state.objectDepth--;
    }

    private static void readToolField(JsonParser parser, ToolParseState state) throws IOException {
        state.fieldName = parser.currentName();
        if (state.current != null && state.objectDepth == 1
                && "inputSchema".equals(state.fieldName)) {
            JsonToken value = parser.nextToken();
            state.current.inputSchema = readSchema(parser, value);
            state.fieldName = "";
        }
    }

    /** Mutable cursor for one tools/list JSON walk. */
    private static final class ToolParseState {

        private final ArrayList<ParsedTool> tools;
        private ParsedTool current;
        private String fieldName = "";
        private boolean inToolsArray;
        private int objectDepth;

        private ToolParseState(ArrayList<ParsedTool> toolsValue) {
            this.tools = toolsValue;
        }
    }

    static String readSchema(JsonParser parser, JsonToken token) throws IOException {
        if (token == null) {
            return "";
        }
        String schema = "";
        if (token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY) {
            StringWriter output = new StringWriter();
            JsonGenerator generator = new JsonFactory().createGenerator(output);
            try {
                generator.copyCurrentStructure(parser);
            } finally {
                generator.close();
            }
            schema = output.toString();
        } else if (token == JsonToken.VALUE_STRING) {
            schema = parser.getText();
        }
        if (schema.length() > MAX_INPUT_SCHEMA_CHARS) {
            return "";
        }
        return schema;
    }

    /** Keeps McpToolAdapter intact while forwarding the advertised schema. */
    static final class SchemaTool implements Tool {

        private final Tool delegate;
        private final String schema;

        SchemaTool(Tool delegateValue, String schemaValue) {
            this.delegate = delegateValue;
            this.schema = schemaValue;
        }

        public String name() {
            return delegate.name();
        }

        public String description() {
            return delegate.description();
        }

        public String inputSchemaJson() {
            if (schema.length() > 0 && schema.charAt(0) == '{') {
                return schema;
            }
            return FALLBACK_SCHEMA;
        }

        public ToolResult execute(String argumentsJson) {
            return delegate.execute(argumentsJson);
        }
    }
}
