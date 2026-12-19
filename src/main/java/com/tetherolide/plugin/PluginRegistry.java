package com.tetherolide.plugin;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.tetherolide.mcp.http.TokenSource;
import com.tetherolide.policy.ErrorText;
import com.tetherolide.plugin.transports.HttpPluginTransport;
import com.tetherolide.plugin.transports.PluginTransport;
import com.tetherolide.plugin.transports.WebSocketPluginTransport;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolRegistry;
import com.tetherolide.tool.ToolResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Loads, verifies and starts trusted plugins without ever running untrusted ones. */
public final class PluginRegistry {

    private static final long MAX_MANIFEST_BYTES = 1024L * 1024L;
    private static final long HANDSHAKE_MILLIS = 5000L;
    private static final long TOOL_CALL_MILLIS = 30000L;
    private static final int MAX_TOOL_NAMES = 64;
    private static final int MAX_TOOL_NAME_CHARS = 128;
    private static final int MAX_DEPENDENCY_DEPTH = 16;
    private static final int MAX_DEPENDENCY_COUNT = 64;
    private static final String TOOL_CAPABILITY = "tool:";

    private final Path directory;
    private final PluginTrustStore trustStore;
    private final boolean allowUnsigned;
    private final Map<String, PluginDescriptor> descriptors;
    private final Map<String, PluginProcess> running;
    private final Map<String, PluginTransport> runningTransports;
    private final Map<String, ArrayList<String>> ownedToolNames;
    private ToolRegistry toolRegistry;
    private TokenSource tokenSource;
    private String trustStoreError = "";

    public PluginRegistry(Path directoryValue) {
        this(directoryValue, defaultTrustStore(directoryValue), false);
    }

    public PluginRegistry(Path directoryValue, PluginTrustStore trustStoreValue,
            boolean allowUnsignedValue) {
        if (directoryValue == null) {
            throw new IllegalArgumentException("Plugin directory is required");
        }
        this.directory = directoryValue;
        this.trustStore = trustStoreValue;
        this.allowUnsigned = allowUnsignedValue;
        this.descriptors = new TreeMap<String, PluginDescriptor>();
        this.running = new HashMap<String, PluginProcess>();
        this.runningTransports = new HashMap<String, PluginTransport>();
        this.ownedToolNames = new HashMap<String, ArrayList<String>>();
    }

    /** Trust keys live next to the plugin directory, under the data directory. */
    private static PluginTrustStore defaultTrustStore(Path directoryValue) {
        Path base = directoryValue.toAbsolutePath().normalize();
        Path parent = base.getParent();
        Path file = parent == null ? base.resolve("plugin-trust.json")
            : parent.resolve("plugin-trust.json");
        return new PluginTrustStore(file);
    }

    public PluginTrustStore getTrustStore() {
        return trustStore;
    }

    public boolean isAllowUnsigned() {
        return allowUnsigned;
    }

    /** Supplies the credential resolver used by manifests that declare a token reference. */
    public void setTokenSource(TokenSource sourceValue) {
        this.tokenSource = sourceValue;
    }

    /** Reads every *.json manifest once; only trusted, intact plugins become runnable. */
    public void loadDirectory() throws IOException {
        stopAll();
        descriptors.clear();
        trustStoreError = "";
        if (trustStore != null) {
            try {
                trustStore.load();
            } catch (IOException error) {
                // why: an unreadable trust store must trust nothing, not abort discovery
                trustStoreError = " Trust store error: " + safe(error);
            }
        }
        if (!Files.isDirectory(directory)) {
            throw new IOException("Plugin directory does not exist: " + directory);
        }
        DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.json");
        try {
            for (Path file : files) {
                loadOne(file);
            }
        } finally {
            files.close();
        }
        resolveDependencies();
    }

    /** Reloads manifests and re-registers tools without restarting the application. */
    public void refresh(ToolRegistry registry) throws IOException {
        loadDirectory();
        registerTools(registry);
    }

    public List<PluginDescriptor> getDescriptors() {
        return new ArrayList<PluginDescriptor>(descriptors.values());
    }

    public PluginDescriptor getDescriptor(String id) {
        if (id == null) {
            return null;
        }
        return descriptors.get(id);
    }

    public boolean isRegistered(String id) {
        PluginDescriptor descriptor = getDescriptor(id);
        return descriptor != null && descriptor.isRegistered();
    }

    public PluginProcess getProcess(String id) {
        if (id == null) {
            return null;
        }
        return running.get(id);
    }

    /**
     * Reports live state for every transport: a stdio process is running or a
     * remote transport is still connected. Used to enable Start and Stop honestly.
     */
    public boolean isRunning(String id) {
        if (id == null) {
            return false;
        }
        PluginProcess process = running.get(id);
        if (process != null && process.isRunning()) {
            return true;
        }
        PluginTransport transport = runningTransports.get(id);
        return transport != null && transport.isConnected();
    }

    /** Starts a registered plugin and its dependencies, dependencies first. */
    public PluginProcess start(String id) throws IOException {
        if (getDescriptor(id) == null) {
            throw new IOException("Unknown plugin: " + id);
        }
        ArrayList<String> order = startOrder(id);
        PluginProcess process = null;
        for (int index = 0; index < order.size(); index++) {
            String current = order.get(index);
            try {
                process = startOne(current);
            } catch (IOException error) {
                if (!current.equals(id)) {
                    PluginDescriptor root = getDescriptor(id);
                    if (root != null) {
                        root.markStartFailed("Dependency '" + current + "' failed to start: "
                            + ErrorText.safe(error.getMessage(), "server error"));
                    }
                }
                throw error;
            }
        }
        return process;
    }

    private PluginProcess startOne(String id) throws IOException {
        PluginDescriptor descriptor = getDescriptor(id);
        if (descriptor == null) {
            throw new IOException("Unknown plugin: " + id);
        }
        if (descriptor.getStatus() == PluginDescriptor.Status.UNTRUSTED) {
            throw new IOException("Plugin '" + id + "' is untrusted; it was not started");
        }
        if (descriptor.getStatus() == PluginDescriptor.Status.INTEGRITY_FAILED) {
            throw new IOException("Plugin '" + id + "' failed integrity verification; it was not started");
        }
        PluginProcess existing = running.get(id);
        if (existing != null && existing.isRunning()) {
            return existing;
        }
        PluginManifest manifest = descriptor.getManifest();
        Path entrypoint = resolveEntrypoint(manifest);
        if (!PluginIntegrity.matches(entrypoint, manifest.getIntegrity())) {
            throw new IOException("Plugin '" + id + "' entrypoint hash no longer matches its manifest");
        }
        verifyExecutable(id, manifest, entrypoint);
        verifyArguments(manifest);
        PluginProcess process = new PluginProcess(manifest.getExecutable(),
            manifest.getArguments(), directory);
        try {
            process.start();
            String handshake = "{\"protocolVersion\":"
                + PluginJson.quote(manifest.getProtocolVersion()) + ",\"pluginId\":"
                + PluginJson.quote(manifest.getId()) + "}";
            String result = process.request("initialize", handshake, HANDSHAKE_MILLIS);
            String reported = PluginJson.field(result, "protocolVersion");
            if (reported.length() > 0 && !manifest.getProtocolVersion().equals(reported)) {
                throw new IOException("Plugin '" + id + "' reported protocol version '"
                    + reported + "' instead of '" + manifest.getProtocolVersion() + "'");
            }
            descriptor.markStarted();
            discoverTools(descriptor, process, null);
        } catch (IOException error) {
            process.close();
            descriptor.markStartFailed("Start failed: " + safe(error));
            throw error;
        }
        running.put(id, process);
        return process;
    }

    /**
     * Topological order for starting: every dependency appears before the
     * plugin that needs it. Fails on missing, cyclic, too deep, too large,
     * untrusted, integrity-failed or version-incompatible dependencies.
     */
    ArrayList<String> startOrder(String id) throws IOException {
        ArrayList<String> order = new ArrayList<String>();
        ArrayList<String> path = new ArrayList<String>();
        HashSet<String> visited = new HashSet<String>();
        collectStartOrder(id, order, path, visited);
        return order;
    }

    private void collectStartOrder(String id, ArrayList<String> order,
            ArrayList<String> path, HashSet<String> visited) throws IOException {
        if (path.contains(id)) {
            throw new IOException("Plugin dependency cycle: " + cycleText(path, id));
        }
        if (visited.contains(id)) {
            return;
        }
        if (path.size() >= MAX_DEPENDENCY_DEPTH) {
            throw new IOException("Plugin dependency graph exceeds maximum depth "
                + MAX_DEPENDENCY_DEPTH + " at '" + id + "'");
        }
        if (visited.size() >= MAX_DEPENDENCY_COUNT) {
            throw new IOException("Plugin dependency graph exceeds maximum size "
                + MAX_DEPENDENCY_COUNT + " at '" + id + "'");
        }
        PluginDescriptor descriptor = getDescriptor(id);
        if (descriptor == null) {
            if (path.isEmpty()) {
                throw new IOException("Unknown plugin: " + id);
            }
            throw new IOException("Missing plugin dependency '" + id + "' required by '"
                + path.get(path.size() - 1) + "'");
        }
        PluginDescriptor.Status status = descriptor.getStatus();
        if (status == PluginDescriptor.Status.UNTRUSTED) {
            throw new IOException("Plugin '" + id + "' is untrusted; it was not started");
        }
        if (status == PluginDescriptor.Status.INTEGRITY_FAILED) {
            throw new IOException("Plugin '" + id
                + "' failed integrity verification; it was not started");
        }
        if (status == PluginDescriptor.Status.DEPENDENCY_FAILED) {
            throw new IOException("Plugin '" + id + "' has unresolved dependencies: "
                + descriptor.getReason());
        }
        visited.add(id);
        path.add(id);
        List<String> specs = descriptor.getManifest().getDependencies();
        for (int index = 0; index < specs.size(); index++) {
            PluginDependency dependency = PluginDependency.parse(specs.get(index));
            PluginDescriptor target = getDescriptor(dependency.getId());
            if (target == null) {
                throw new IOException("Missing plugin dependency '" + dependency.getId()
                    + "' required by '" + id + "'");
            }
            if (!dependency.isSatisfiedBy(target.getManifest().getVersion())) {
                throw new IOException("Plugin dependency '" + dependency.getId()
                    + "' version " + target.getManifest().getVersion()
                    + " does not satisfy minimum " + dependency.getMinimumVersion()
                    + " required by '" + id + "'");
            }
            collectStartOrder(dependency.getId(), order, path, visited);
        }
        path.remove(path.size() - 1);
        order.add(id);
    }

    private static String cycleText(ArrayList<String> path, String repeated) {
        StringBuilder text = new StringBuilder();
        int from = path.indexOf(repeated);
        for (int index = from; index < path.size(); index++) {
            text.append(path.get(index)).append(" -> ");
        }
        text.append(repeated);
        return text.toString();
    }

    /** Marks every registered plugin whose declared dependencies cannot be resolved. */
    private void resolveDependencies() {
        ArrayList<String> ids = new ArrayList<String>(descriptors.keySet());
        for (int index = 0; index < ids.size(); index++) {
            PluginDescriptor descriptor = descriptors.get(ids.get(index));
            if (descriptor.getStatus() != PluginDescriptor.Status.REGISTERED) {
                continue;
            }
            try {
                startOrder(ids.get(index));
            } catch (IOException error) {
                descriptor.markDependencyFailed(error.getMessage());
            }
        }
    }


    /** Starts trusted plugins and exposes their declared and discovered tools. */
    public void registerTools(ToolRegistry registry) {
        if (registry == null) {
            return;
        }
        // why: a process or transport that died between calls must not leave tools behind
        unregisterDeadTools();
        ArrayList<String> order = registrationOrder();
        for (int index = 0; index < order.size(); index++) {
            PluginDescriptor descriptor = getDescriptor(order.get(index));
            if (descriptor == null || !descriptor.isRunnable()) {
                continue; // why: untrusted and integrity-failed plugins never start
            }
            if ("stdio".equals(descriptor.getManifest().getTransport())) {
                registerStdioTools(registry, descriptor);
            } else {
                registerRemoteTools(registry, descriptor);
            }
        }
    }

    /** Topological order over every runnable plugin so dependencies register first. */
    private ArrayList<String> registrationOrder() {
        ArrayList<String> order = new ArrayList<String>();
        ArrayList<String> path = new ArrayList<String>();
        HashSet<String> visited = new HashSet<String>();
        for (PluginDescriptor descriptor : descriptors.values()) {
            if (descriptor.isRunnable()) {
                collectRegistrationOrder(descriptor.getManifest().getId(), order, path, visited);
            }
        }
        return order;
    }

    private void collectRegistrationOrder(String id, ArrayList<String> order,
            ArrayList<String> path, HashSet<String> visited) {
        if (path.contains(id) || visited.contains(id)) {
            return;
        }
        PluginDescriptor descriptor = getDescriptor(id);
        if (descriptor == null) {
            return;
        }
        visited.add(id);
        path.add(id);
        boolean broken = false;
        List<String> specs = descriptor.getManifest().getDependencies();
        for (int index = 0; index < specs.size(); index++) {
            try {
                PluginDependency dependency = PluginDependency.parse(specs.get(index));
                collectRegistrationOrder(dependency.getId(), order, path, visited);
            } catch (IOException error) {
                broken = true; // why: broken declarations stay visible on the descriptor
                break;
            }
        }
        path.remove(path.size() - 1);
        if (!broken) {
            order.add(id);
        }
    }

    private void registerStdioTools(ToolRegistry registry, PluginDescriptor descriptor) {
        String id = descriptor.getManifest().getId();
        PluginProcess process = running.get(id);
        if (process == null || !process.isRunning()) {
            try {
                process = start(id);
            } catch (IOException error) {
                descriptor.markStartFailed("Start failed: " + safe(error));
                return;
            }
        }
        registerTools(registry, descriptor, process, null);
    }

    private void registerRemoteTools(ToolRegistry registry, PluginDescriptor descriptor) {
        String id = descriptor.getManifest().getId();
        if (runningTransports.containsKey(id)) {
            return; // why: connect once even if registration is repeated
        }
        PluginManifest manifest = descriptor.getManifest();
        if (!descriptor.isRunnable()) {
            return; // why: trust is checked before any transport connects
        }
        try {
            ArrayList<String> order = startOrder(id);
            for (int index = 0; index + 1 < order.size(); index++) {
                String dependencyId = order.get(index);
                if (!isRunning(dependencyId)) {
                    descriptor.markStartFailed("Dependency '" + dependencyId
                        + "' is not running");
                    return;
                }
            }
        } catch (IOException error) {
            descriptor.markStartFailed("Dependencies not resolved: " + safe(error));
            return;
        }
        PluginTransport transport = null;
        try {
            transport = connectTransport(descriptor);
            if (transport == null) {
                return;
            }
            String handshake = "{\"protocolVersion\":"
                + PluginJson.quote(manifest.getProtocolVersion()) + ",\"pluginId\":"
                + PluginJson.quote(id) + "}";
            String result = transport.request("initialize", handshake, HANDSHAKE_MILLIS);
            String reported = PluginJson.field(result, "protocolVersion");
            if (reported.length() > 0 && !manifest.getProtocolVersion().equals(reported)) {
                throw new IOException("Plugin '" + id + "' reported protocol version '"
                    + reported + "'");
            }
            descriptor.markStarted();
            discoverTools(descriptor, null, transport);
        } catch (IOException error) {
            if (transport != null) {
                transport.close();
            }
            descriptor.markStartFailed("Start failed: " + safe(error));
            return;
        }
        runningTransports.put(id, transport);
        registerTools(registry, descriptor, null, transport);
    }

    private void registerTools(ToolRegistry registry, PluginDescriptor descriptor,
            PluginProcess process, PluginTransport transport) {
        List<String> names = descriptor.getToolNames();
        if (names.isEmpty()) {
            names = declaredToolNames(descriptor.getManifest());
            descriptor.setToolNames(names);
        }
        ArrayList<Tool> tools = new ArrayList<Tool>();
        for (int index = 0; index < names.size(); index++) {
            tools.add(new RegisteredTool(descriptor, process, transport, names.get(index)));
        }
        replaceOwnedTools(descriptor.getManifest().getId(), registry, tools);
    }

    /**
     * Atomically swaps one plugin's tools: the previously owned names are removed
     * before the new ones are registered, so a rescan never leaves stale entries.
     */
    private void replaceOwnedTools(String id, ToolRegistry registry, ArrayList<Tool> tools) {
        synchronized (ownedToolNames) {
            unregisterOwnedLocked(id);
            this.toolRegistry = registry;
            ArrayList<String> names = new ArrayList<String>();
            for (int index = 0; index < tools.size(); index++) {
                Tool tool = tools.get(index);
                registry.register(tool);
                names.add(tool.name());
            }
            ownedToolNames.put(id, names);
        }
    }

    /** Removes the tools one plugin owns and returns how many names were tracked. */
    public int unregisterOwned(String id) {
        synchronized (ownedToolNames) {
            return unregisterOwnedLocked(id);
        }
    }

    private int unregisterOwnedLocked(String id) {
        ArrayList<String> names = ownedToolNames.remove(id);
        if (names == null) {
            return 0;
        }
        if (toolRegistry != null) {
            for (int index = 0; index < names.size(); index++) {
                toolRegistry.unregister(names.get(index));
            }
        }
        return names.size();
    }

    /** Drops tools owned by plugins whose process exited or transport disconnected. */
    public int unregisterDeadTools() {
        synchronized (ownedToolNames) {
            ArrayList<String> dead = new ArrayList<String>();
            for (String id : new ArrayList<String>(ownedToolNames.keySet())) {
                if (!isRunning(id)) {
                    dead.add(id);
                }
            }
            int removed = 0;
            for (int index = 0; index < dead.size(); index++) {
                removed += unregisterOwnedLocked(dead.get(index));
            }
            return removed;
        }
    }

    /** Calls tools/list after a good handshake and merges names with declared capabilities. */
    private void discoverTools(PluginDescriptor descriptor, PluginProcess process,
            PluginTransport transport) {
        ArrayList<String> discovered = new ArrayList<String>();
        try {
            String response;
            if (transport != null) {
                response = transport.request("tools/list", "{}", HANDSHAKE_MILLIS);
            } else {
                response = process.request("tools/list", "{}", HANDSHAKE_MILLIS);
            }
            discovered = parseToolNames(response);
        } catch (IOException error) {
            descriptor.setMessage("Tool discovery failed: " + safe(error)
                + "; using capabilities declared in the manifest");
            return;
        }
        ArrayList<String> merged = declaredToolNames(descriptor.getManifest());
        for (int index = 0; index < discovered.size(); index++) {
            addName(merged, discovered.get(index));
        }
        descriptor.setToolNames(merged);
        if (merged.size() > declaredToolNames(descriptor.getManifest()).size()) {
            descriptor.setMessage("Discovered " + merged.size() + " tool(s) at runtime");
        } else {
            descriptor.setMessage("");
        }
    }

    private PluginTransport connectTransport(PluginDescriptor descriptor) throws IOException {
        // why: trust is re-checked at the network boundary before any socket is opened
        if (!descriptor.isRunnable()) {
            throw new IOException("Plugin '" + descriptor.getManifest().getId()
                + "' is not trusted; no transport connected");
        }
        PluginManifest manifest = descriptor.getManifest();
        String endpoint = manifest.getEndpoint();
        String reference = manifest.getTokenReference();
        if ("http".equals(manifest.getTransport())) {
            HttpPluginTransport transport;
            if (reference.length() > 0) {
                transport = new HttpPluginTransport(endpoint, tokenSource, reference);
            } else {
                transport = new HttpPluginTransport(endpoint);
            }
            transport.connect();
            return transport;
        }
        if ("websocket".equals(manifest.getTransport())) {
            WebSocketPluginTransport transport;
            if (reference.length() > 0) {
                transport = new WebSocketPluginTransport(endpoint, tokenSource, reference);
            } else {
                transport = new WebSocketPluginTransport(endpoint);
            }
            transport.connect();
            return transport;
        }
        return null; // why: stdio uses a child process instead of a network transport
    }

    private static ArrayList<String> declaredToolNames(PluginManifest manifest) {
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

    private static void addName(ArrayList<String> names, String name) {
        if (name != null && name.length() > 0 && name.length() <= MAX_TOOL_NAME_CHARS
                && names.size() < MAX_TOOL_NAMES && !names.contains(name)) {
            names.add(name);
        }
    }

    private static ArrayList<String> parseToolNames(String json) {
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

    private static String safe(IOException error) {
        return ErrorText.safe(error.getMessage(), "server error");
    }

    /** Stops a plugin after stopping every plugin that depends on it. */
    public boolean stop(String id) {
        ArrayList<String> order = stopOrder(id);
        boolean stopped = false;
        for (int index = 0; index < order.size(); index++) {
            if (stopOne(order.get(index))) {
                stopped = true;
            }
        }
        return stopped;
    }

    /** Reverse topological order: dependents first, the requested plugin last. */
    ArrayList<String> stopOrder(String id) {
        ArrayList<String> order = new ArrayList<String>();
        HashSet<String> visited = new HashSet<String>();
        collectStopOrder(id, order, visited, 0);
        return order;
    }

    private void collectStopOrder(String id, ArrayList<String> order,
            HashSet<String> visited, int depth) {
        if (id == null || depth > MAX_DEPENDENCY_DEPTH || !visited.add(id)) {
            return;
        }
        for (PluginDescriptor descriptor : descriptors.values()) {
            if (dependsOn(descriptor.getManifest(), id)) {
                collectStopOrder(descriptor.getManifest().getId(), order, visited, depth + 1);
            }
        }
        order.add(id);
    }

    private static boolean dependsOn(PluginManifest manifest, String id) {
        List<String> specs = manifest.getDependencies();
        for (int index = 0; index < specs.size(); index++) {
            try {
                if (PluginDependency.parse(specs.get(index)).getId().equals(id)) {
                    return true;
                }
            } catch (IOException error) {
                // why: an unparseable declaration cannot be a dependency edge
            }
        }
        return false;
    }

    private boolean stopOne(String id) {
        PluginProcess process;
        PluginTransport transport;
        int unregistered;
        synchronized (ownedToolNames) {
            process = running.remove(id);
            transport = runningTransports.remove(id);
            unregistered = unregisterOwnedLocked(id);
        }
        if (process == null && transport == null && unregistered == 0) {
            return false;
        }
        if (process != null) {
            process.close();
        }
        if (transport != null) {
            transport.close();
        }
        return true;
    }

    public void stopAll() {
        ArrayList<String> ids = new ArrayList<String>(running.keySet());
        ArrayList<String> transportIds = new ArrayList<String>(runningTransports.keySet());
        for (int index = 0; index < transportIds.size(); index++) {
            String id = transportIds.get(index);
            if (!ids.contains(id)) {
                ids.add(id);
            }
        }
        synchronized (ownedToolNames) {
            for (String id : new ArrayList<String>(ownedToolNames.keySet())) {
                if (!ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        for (int index = 0; index < ids.size(); index++) {
            stop(ids.get(index));
        }
    }

    private void loadOne(Path file) throws IOException {
        long size = Files.size(file);
        if (size > MAX_MANIFEST_BYTES) {
            throw new IOException("Plugin manifest exceeds the size limit: " + file);
        }
        String json = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        PluginManifest manifest = PluginManifest.parse(json);
        if (descriptors.containsKey(manifest.getId())) {
            throw new IOException("Duplicate plugin id: " + manifest.getId());
        }
        PluginTrustStatus trust = evaluateTrust(manifest);
        if (trust == PluginTrustStatus.SIGNED_UNKNOWN_KEY) {
            descriptors.put(manifest.getId(), new PluginDescriptor(manifest,
                PluginDescriptor.Status.UNTRUSTED,
                "Plugin is signed by unknown key " + manifest.getSignatureKeyId()
                    + "; import it with PluginKeyTool." + trustStoreError,
                trust, false, ""));
            return;
        }
        if (trust == PluginTrustStatus.INVALID_SIGNATURE) {
            descriptors.put(manifest.getId(), new PluginDescriptor(manifest,
                PluginDescriptor.Status.UNTRUSTED,
                "Plugin signature is invalid; the manifest was modified or signed "
                    + "by a different key", trust, false, ""));
            return;
        }
        String warning = "";
        if (trust == PluginTrustStatus.UNSIGNED) {
            if (!allowUnsigned) {
                descriptors.put(manifest.getId(), new PluginDescriptor(manifest,
                    PluginDescriptor.Status.UNTRUSTED,
                    "Plugin is unsigned; set plugin.allowUnsigned to run it", trust, false, ""));
                return;
            }
            warning = "Unsigned plugin allowed by plugin.allowUnsigned; "
                + "its publisher is not authenticated.";
        }
        try {
            Path entrypoint = resolveEntrypoint(manifest);
            if (!PluginIntegrity.matches(entrypoint, manifest.getIntegrity())) {
                descriptors.put(manifest.getId(), new PluginDescriptor(manifest,
                    PluginDescriptor.Status.INTEGRITY_FAILED,
                    "Entrypoint SHA-256 does not match the manifest", trust, false, warning));
                return;
            }
        } catch (IOException error) {
            descriptors.put(manifest.getId(), new PluginDescriptor(manifest,
                PluginDescriptor.Status.INTEGRITY_FAILED, error.getMessage(),
                trust, false, warning));
            return;
        }
        descriptors.put(manifest.getId(), new PluginDescriptor(manifest,
            PluginDescriptor.Status.REGISTERED, "", trust, true, warning));
    }

    /** Verifies the publisher signature before the self-declared hash is considered. */
    private PluginTrustStatus evaluateTrust(PluginManifest manifest) {
        if (!manifest.isSigned()) {
            return PluginTrustStatus.UNSIGNED;
        }
        PublicKey key = null;
        if (trustStore != null) {
            key = trustStore.publicKey(manifest.getSignatureKeyId());
        }
        return PluginSignature.verify(manifest, key);
    }

    private Path resolveEntrypoint(PluginManifest manifest) throws IOException {
        Path declared = Paths.get(manifest.getEntrypoint());
        Path base = directory.toAbsolutePath().normalize();
        Path resolved = (declared.isAbsolute() ? declared : base.resolve(declared)).normalize();
        if (!resolved.toAbsolutePath().normalize().startsWith(base)) {
            throw new IOException("Plugin entrypoint escapes its directory: "
                + manifest.getEntrypoint());
        }
        if (!Files.isRegularFile(resolved)) {
            throw new IOException("Plugin entrypoint is not a regular file: "
                + manifest.getEntrypoint());
        }
        try {
            if (!resolved.toRealPath().startsWith(base.toRealPath())) {
                throw new IOException("Plugin entrypoint escapes its directory: "
                    + manifest.getEntrypoint());
            }
        } catch (IOException error) {
            throw new IOException("Plugin entrypoint escapes its directory: "
                + manifest.getEntrypoint(), error);
        }
        return resolved;
    }

    /**
     * why: the entrypoint hash used to be verified while a different executable was
     * launched. The executable must live inside the plugin directory and match the
     * manifest hash, unless it is the verified entrypoint itself.
     */
    private void verifyExecutable(String id, PluginManifest manifest, Path entrypoint)
            throws IOException {
        Path executable = resolvePluginFile(manifest.getExecutable(), "executable");
        if (!Files.isRegularFile(executable)) {
            throw new IOException("Plugin '" + id + "' executable is not a regular file: "
                + manifest.getExecutable());
        }
        if (executable.toRealPath().equals(entrypoint.toRealPath())) {
            return;
        }
        if (!PluginIntegrity.matches(executable, manifest.getIntegrity())) {
            throw new IOException("Plugin '" + id
                + "' executable hash does not match its manifest");
        }
    }

    /** Rejects any existing file argument that resolves outside the plugin directory. */
    private void verifyArguments(PluginManifest manifest) throws IOException {
        List<String> arguments = manifest.getArguments();
        Path base = directory.toAbsolutePath().normalize();
        Path baseReal = base.toRealPath();
        for (int index = 0; index < arguments.size(); index++) {
            String argument = arguments.get(index);
            if (argument == null || argument.length() == 0 || argument.charAt(0) == '-') {
                continue;
            }
            Path candidate;
            try {
                candidate = Paths.get(argument);
            } catch (InvalidPathException error) {
                continue; // why: flags, URLs and class names are not file paths
            }
            Path resolved = candidate.isAbsolute() ? candidate.normalize()
                : base.resolve(candidate).normalize();
            if (Files.exists(resolved) && !resolved.toRealPath().startsWith(baseReal)) {
                throw new IOException("Plugin argument escapes its directory: " + argument);
            }
        }
    }

    /** Resolves a manifest path and proves its real location stays inside the plugin directory. */
    private Path resolvePluginFile(String value, String kind) throws IOException {
        if (value == null || value.trim().length() == 0) {
            throw new IOException("Plugin " + kind + " is empty");
        }
        Path base = directory.toAbsolutePath().normalize();
        Path declared = Paths.get(value);
        Path resolved = (declared.isAbsolute() ? declared : base.resolve(declared)).normalize();
        if (!resolved.toAbsolutePath().normalize().startsWith(base)) {
            throw new IOException("Plugin " + kind + " escapes its directory: " + value);
        }
        if (!Files.exists(resolved)) {
            throw new IOException("Plugin " + kind + " does not exist: " + value);
        }
        try {
            if (!resolved.toRealPath().startsWith(base.toRealPath())) {
                throw new IOException("Plugin " + kind + " escapes its directory: " + value);
            }
        } catch (IOException error) {
            throw new IOException("Plugin " + kind + " escapes its directory: " + value, error);
        }
        return resolved;
    }

    /** Named tool that authorizes against the merged tool set of a trusted plugin. */
    private static final class RegisteredTool implements Tool {

        private final PluginDescriptor descriptor;
        private final PluginProcess process;
        private final PluginTransport transport;
        private final String toolName;

        RegisteredTool(PluginDescriptor descriptorValue, PluginProcess processValue,
                PluginTransport transportValue, String toolNameValue) {
            this.descriptor = descriptorValue;
            this.process = processValue;
            this.transport = transportValue;
            this.toolName = toolNameValue;
        }

        public String name() {
            return "plugin_" + descriptor.getManifest().getId() + "_" + toolName;
        }

        public String description() {
            return "Plugin tool " + toolName + " from " + descriptor.getManifest().getName();
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\"}";
        }

        public ToolResult execute(String argumentsJson) {
            if (!descriptor.isRunnable() || !descriptor.getToolNames().contains(toolName)) {
                return ToolResult.failure("Plugin tool is not available");
            }
            if (!connected()) {
                return ToolResult.failure("Plugin is not connected");
            }
            String arguments = argumentsJson == null || argumentsJson.trim().length() == 0
                ? "{}" : argumentsJson;
            String parameters = "{\"name\":" + PluginJson.quote(toolName)
                + ",\"arguments\":" + arguments + "}";
            try {
                String result = request("tools/call", parameters, TOOL_CALL_MILLIS);
                String output = PluginJson.field(result, "output");
                if (output.length() == 0) {
                    output = result;
                }
                return ToolResult.success(output);
            } catch (IOException error) {
                return ToolResult.failure(error.getMessage());
            }
        }

        private boolean connected() {
            if (transport != null) {
                return transport.isConnected();
            }
            return process != null && process.isRunning();
        }

        private String request(String method, String paramsJson, long timeoutMillis)
                throws IOException {
            if (transport != null) {
                return transport.request(method, paramsJson, timeoutMillis);
            }
            if (process != null) {
                return process.request(method, paramsJson, timeoutMillis);
            }
            throw new IOException("Plugin is not connected");
        }
    }
}
