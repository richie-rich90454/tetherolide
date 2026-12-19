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

/** One MCP server session: connection, discovery, refresh and recovery. */
    final class McpServerSession implements McpEndpoint {

        private final McpManager owner;
        private final McpServerConfig config;
        private final SessionNotifications notifications;
        private volatile McpEndpoint connection;
        private volatile String lastError = "";
        private volatile String lastNotificationRaw = "";
        private volatile List<McpToolInfo> tools = new ArrayList<McpToolInfo>();
        private volatile List<McpResourceInfo> resources = new ArrayList<McpResourceInfo>();
        private volatile List<McpResourceTemplateInfo> templates =
            new ArrayList<McpResourceTemplateInfo>();
        private volatile List<McpPromptInfo> prompts = new ArrayList<McpPromptInfo>();
        private volatile List<String> subscribedUris = new ArrayList<String>();
        private volatile boolean toolsDirty;
        private volatile boolean resourcesDirty;
        private volatile boolean promptsDirty;
        private volatile boolean closed;
        private volatile boolean recoveryExhausted;

        McpServerSession(McpManager ownerValue, McpServerConfig value) {
            this.owner = ownerValue;
            this.config = value;
            this.notifications = new SessionNotifications(this);
        }

        synchronized int connectAndDiscover() {
            synchronized (this) {
                if (closed) {
                    return 0;
                }
                try {
                    McpEndpoint fresh = openConnection();
                    replaceConnection(fresh);
                    int count = discover(fresh);
                    recoveryExhausted = false;
                    lastError = "";
                    return count;
                } catch (Exception error) {
                    lastError = McpManager.safeError(error);
                    closeConnectionOnly();
                    return 0;
                }
            }
        }

        public String request(String method, String paramsJson, int timeoutSeconds)
                throws IOException {
            applyPendingRefreshes();
            McpEndpoint current = connection;
            if (current == null || !current.isConnected()) {
                recover("the connection is not open");
                current = connection;
            }
            if (current == null) {
                throw new IOException("MCP server '" + config.getId() + "' is not connected");
            }
            try {
                return current.request(method, paramsJson, timeoutSeconds);
            } catch (IOException error) {
                if (current.isConnected()) {
                    throw error;
                }
                recover("the connection was lost");
                McpEndpoint retry = connection;
                if (retry == null) {
                    throw new IOException(
                        "MCP server '" + config.getId() + "' is not connected");
                }
                return retry.request(method, paramsJson, timeoutSeconds);
            }
        }

        public boolean isConnected() {
            McpEndpoint current = connection;
            return !closed && current != null && current.isConnected();
        }

        public String getNegotiatedVersion() {
            McpEndpoint current = connection;
            return current == null ? "" : current.getNegotiatedVersion();
        }

        public String getCapabilitiesJson() {
            McpEndpoint current = connection;
            return current == null ? "{}" : current.getCapabilitiesJson();
        }

        public void close() {
            closed = true;
            closeConnectionOnly();
            owner.unregisterOwnedTools(config.getId());
        }

        boolean reconnectNow() {
            synchronized (this) {
                recoveryExhausted = false;
            }
            try {
                recover("manual reconnect");
                return true;
            } catch (IOException error) {
                lastError = McpManager.safeError(error);
                return false;
            }
        }

        void applyPendingRefreshes() {
            synchronized (this) {
                if (closed) {
                    return;
                }
                McpEndpoint current = connection;
                if (current == null) {
                    return;
                }
                boolean wantTools = toolsDirty;
                boolean wantResources = resourcesDirty;
                boolean wantPrompts = promptsDirty;
                toolsDirty = false;
                resourcesDirty = false;
                promptsDirty = false;
                try {
                    if (wantTools) {
                        tools = new ArrayList<McpToolInfo>();
                        owner.unregisterOwnedTools(config.getId());
                        registerTools(discoverTools(current));
                    }
                    if (wantResources) {
                        resources = listResources(current);
                        templates = listTemplates(current);
                    }
                    if (wantPrompts) {
                        prompts = listPrompts(current);
                    }
                } catch (Exception error) {
                    lastError = McpManager.safeError(error);
                    if (wantTools) {
                        toolsDirty = true;
                    }
                    if (wantResources) {
                        resourcesDirty = true;
                    }
                    if (wantPrompts) {
                        promptsDirty = true;
                    }
                }
            }
        }

        boolean subscribe(String uri) throws IOException {
            McpEndpoint current = connection;
            if (current == null || !current.isConnected()) {
                throw new IOException("MCP server '" + config.getId() + "' is not connected");
            }
            if (!McpManager.declaresSubscribe(current.getCapabilitiesJson())) {
                throw new IOException("MCP server '" + config.getId()
                    + "' does not advertise resource subscriptions");
            }
            List<String> currentUris = subscribedUris;
            if (currentUris.contains(uri)) {
                return true;
            }
            if (currentUris.size() >= McpManager.MAX_SUBSCRIPTIONS) {
                throw new IOException("MCP subscription limit reached");
            }
            current.request("resources/subscribe", "{\"uri\":" + McpJson.quote(uri) + "}", 20);
            ArrayList<String> updated = new ArrayList<String>(currentUris);
            updated.add(uri);
            subscribedUris = updated;
            return true;
        }

        boolean unsubscribe(String uri) throws IOException {
            McpEndpoint current = connection;
            if (current == null || !current.isConnected()) {
                throw new IOException("MCP server '" + config.getId() + "' is not connected");
            }
            List<String> currentUris = subscribedUris;
            if (!currentUris.contains(uri)) {
                return false;
            }
            current.request("resources/unsubscribe", "{\"uri\":" + McpJson.quote(uri) + "}", 20);
            ArrayList<String> updated = new ArrayList<String>(currentUris);
            updated.remove(uri);
            subscribedUris = updated;
            return true;
        }

        McpServerStatus status() {
            McpServerStatus result = new McpServerStatus();
            result.setId(config.getId());
            result.setName(config.getName());
            result.setTransport(config.getTransport());
            McpEndpoint current = connection;
            result.setConnected(!closed && current != null && current.isConnected());
            result.setNegotiatedVersion(current == null ? "" : current.getNegotiatedVersion());
            result.setLastError(lastError);
            result.setLastNotification(lastNotificationRaw);
            result.setTools(new ArrayList<McpToolInfo>(tools));
            result.setResources(new ArrayList<McpResourceInfo>(resources));
            result.setResourceTemplates(new ArrayList<McpResourceTemplateInfo>(templates));
            result.setPrompts(new ArrayList<McpPromptInfo>(prompts));
            return result;
        }

        void handleNotification(String method, String paramsJson) {
            String params = paramsJson == null || paramsJson.length() == 0 ? "{}" : paramsJson;
            lastNotificationRaw = "{\"method\":" + McpJson.quote(method)
                + ",\"params\":" + params + "}";
            if ("notifications/tools/list_changed".equals(method)) {
                toolsDirty = true;
                owner.scheduleRefresh(this);
            } else if ("notifications/resources/list_changed".equals(method)) {
                resourcesDirty = true;
                owner.scheduleRefresh(this);
            } else if ("notifications/prompts/list_changed".equals(method)) {
                promptsDirty = true;
                owner.scheduleRefresh(this);
            }
        }

        private McpEndpoint openConnection() throws IOException {
            if (McpManager.isRemote(config)) {
                HttpMcpClient client = new HttpMcpClient(McpManager.httpConfig(config), owner.tokenSource);
                client.setNotificationListener(notifications);
                client.connect();
                client.initialize();
                return client;
            }
            McpClient client = new McpClient(config);
            client.setNotificationListener(notifications);
            client.connect();
            return client;
        }

        private void replaceConnection(McpEndpoint fresh) {
            McpEndpoint old = connection;
            connection = fresh;
            if (old != null && old != fresh) {
                owner.removeConnection(old);
                old.close();
            }
            if (fresh != null) {
                owner.addConnection(fresh);
            }
        }

        private void closeConnectionOnly() {
            McpEndpoint current = connection;
            connection = null;
            if (current != null) {
                owner.removeConnection(current);
                current.close();
            }
            // why: a dead connection must not keep serving tools under its old names
            owner.unregisterOwnedTools(config.getId());
        }

        private synchronized void recover(String reason) throws IOException {
            if (closed) {
                throw new IOException("MCP server '" + config.getId() + "' is closed");
            }
            if (recoveryExhausted) {
                throw new IOException("MCP server '" + config.getId()
                    + "' is unavailable after bounded reconnect attempts; reconnect manually");
            }
            lastError = reason;
            long delay = McpManager.INITIAL_BACKOFF_MS;
            for (int attempt = 1; attempt <= McpManager.MAX_RECONNECT_ATTEMPTS; attempt++) {
                closeConnectionOnly();
                try {
                    McpEndpoint fresh = openConnection();
                    replaceConnection(fresh);
                    discover(fresh);
                    recoveryExhausted = false;
                    lastError = "";
                    return;
                } catch (Exception error) {
                    lastError = McpManager.safeError(error);
                    closeConnectionOnly();
                    if (attempt < McpManager.MAX_RECONNECT_ATTEMPTS) {
                        sleepBounded(delay);
                    }
                    delay = Math.min(delay * 2, McpManager.MAX_BACKOFF_MS);
                }
            }
            recoveryExhausted = true;
            throw new IOException("MCP server '" + config.getId()
                + "' could not be reconnected after " + McpManager.MAX_RECONNECT_ATTEMPTS
                + " attempts: " + lastError);
        }

        private void sleepBounded(long millis) throws IOException {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException("MCP reconnect interrupted");
            }
        }

        private int discover(McpEndpoint endpoint) throws IOException {
            int registered = registerTools(discoverTools(endpoint));
            resources = listResourcesIfDeclared(endpoint);
            templates = listTemplatesIfDeclared(endpoint);
            prompts = listPromptsIfDeclared(endpoint);
            resubscribe(endpoint);
            return registered;
        }

        private List<McpManager.ParsedTool> discoverTools(McpEndpoint endpoint) throws IOException {
            ArrayList<McpManager.ParsedTool> all = new ArrayList<McpManager.ParsedTool>();
            String cursor = "";
            for (int page = 0; page < McpManager.MAX_PAGES
                    && all.size() < McpDiscovery.MAX_LIST_ITEMS; page++) {
                String reply = listPage(endpoint, "tools/list", cursor);
                List<McpManager.ParsedTool> parsed = McpManager.parseTools(reply);
                for (int index = 0; index < parsed.size()
                        && all.size() < McpDiscovery.MAX_LIST_ITEMS; index++) {
                    all.add(parsed.get(index));
                }
                cursor = McpJson.field(reply, "nextCursor");
                if (cursor.length() == 0) {
                    break;
                }
            }
            return all;
        }

        private int registerTools(List<McpManager.ParsedTool> parsed) {
            ArrayList<McpToolInfo> infos = new ArrayList<McpToolInfo>();
            ArrayList<Tool> adapters = new ArrayList<Tool>();
            for (int index = 0; index < parsed.size(); index++) {
                McpManager.ParsedTool tool = parsed.get(index);
                infos.add(tool.info);
                if (McpManager.isRemote(config) && !config.isTrusted()) {
                    // Untrusted HTTP servers may be discovered but never expose tools.
                    continue;
                }
                if (McpManager.isRemote(config)) {
                    adapters.add(new McpManager.SchemaTool(
                        new HttpMcpToolAdapter(this, tool.info, true), tool.inputSchema));
                } else {
                    adapters.add(new McpManager.SchemaTool(
                        new McpToolAdapter(this, tool.info, config.isTrusted()),
                        tool.inputSchema));
                }
            }
            owner.replaceOwnedTools(config.getId(), adapters);
            tools = infos;
            return adapters.size();
        }

        private String listPage(McpEndpoint endpoint, String method, String cursor)
                throws IOException {
            String params = cursor.length() == 0
                ? "{}" : "{\"cursor\":" + McpJson.quote(cursor) + "}";
            String reply = endpoint.request(method, params, 20);
            if (reply.length() > McpManager.MAX_LIST_REPLY_CHARS) {
                throw new IOException("MCP listing exceeds the size limit");
            }
            return reply;
        }

        private List<McpResourceInfo> listResourcesIfDeclared(McpEndpoint endpoint) {
            if (!McpManager.declares(endpoint.getCapabilitiesJson(), "resources")) {
                return new ArrayList<McpResourceInfo>();
            }
            try {
                return listResources(endpoint);
            } catch (IOException error) {
                lastError = McpManager.safeError(error);
                return new ArrayList<McpResourceInfo>();
            }
        }

        private List<McpResourceTemplateInfo> listTemplatesIfDeclared(McpEndpoint endpoint) {
            if (!McpManager.declares(endpoint.getCapabilitiesJson(), "resources")) {
                return new ArrayList<McpResourceTemplateInfo>();
            }
            try {
                return listTemplates(endpoint);
            } catch (IOException error) {
                lastError = McpManager.safeError(error);
                return new ArrayList<McpResourceTemplateInfo>();
            }
        }

        private List<McpPromptInfo> listPromptsIfDeclared(McpEndpoint endpoint) {
            if (!McpManager.declares(endpoint.getCapabilitiesJson(), "prompts")) {
                return new ArrayList<McpPromptInfo>();
            }
            try {
                return listPrompts(endpoint);
            } catch (IOException error) {
                lastError = McpManager.safeError(error);
                return new ArrayList<McpPromptInfo>();
            }
        }

        private List<McpResourceInfo> listResources(McpEndpoint endpoint) throws IOException {
            ArrayList<McpResourceInfo> all = new ArrayList<McpResourceInfo>();
            String cursor = "";
            for (int page = 0; page < McpManager.MAX_PAGES
                    && all.size() < McpDiscovery.MAX_LIST_ITEMS; page++) {
                String reply = listPage(endpoint, "resources/list", cursor);
                List<McpResourceInfo> parsed = McpDiscovery.parseResources(reply);
                for (int index = 0; index < parsed.size()
                        && all.size() < McpDiscovery.MAX_LIST_ITEMS; index++) {
                    all.add(parsed.get(index));
                }
                cursor = McpJson.field(reply, "nextCursor");
                if (cursor.length() == 0) {
                    break;
                }
            }
            return all;
        }

        private List<McpResourceTemplateInfo> listTemplates(McpEndpoint endpoint)
                throws IOException {
            ArrayList<McpResourceTemplateInfo> all =
                new ArrayList<McpResourceTemplateInfo>();
            String cursor = "";
            for (int page = 0; page < McpManager.MAX_PAGES
                    && all.size() < McpDiscovery.MAX_LIST_ITEMS; page++) {
                String reply = listPage(endpoint, "resources/templates/list", cursor);
                List<McpResourceTemplateInfo> parsed = McpDiscovery.parseTemplates(reply);
                for (int index = 0; index < parsed.size()
                        && all.size() < McpDiscovery.MAX_LIST_ITEMS; index++) {
                    all.add(parsed.get(index));
                }
                cursor = McpJson.field(reply, "nextCursor");
                if (cursor.length() == 0) {
                    break;
                }
            }
            return all;
        }

        private List<McpPromptInfo> listPrompts(McpEndpoint endpoint) throws IOException {
            ArrayList<McpPromptInfo> all = new ArrayList<McpPromptInfo>();
            String cursor = "";
            for (int page = 0; page < McpManager.MAX_PAGES
                    && all.size() < McpDiscovery.MAX_LIST_ITEMS; page++) {
                String reply = listPage(endpoint, "prompts/list", cursor);
                List<McpPromptInfo> parsed = McpDiscovery.parsePrompts(reply);
                for (int index = 0; index < parsed.size()
                        && all.size() < McpDiscovery.MAX_LIST_ITEMS; index++) {
                    all.add(parsed.get(index));
                }
                cursor = McpJson.field(reply, "nextCursor");
                if (cursor.length() == 0) {
                    break;
                }
            }
            return all;
        }

        private void resubscribe(McpEndpoint endpoint) {
            List<String> uris = subscribedUris;
            if (uris.isEmpty() || !McpManager.declaresSubscribe(endpoint.getCapabilitiesJson())) {
                return;
            }
            for (int index = 0; index < uris.size(); index++) {
                try {
                    endpoint.request("resources/subscribe",
                        "{\"uri\":" + McpJson.quote(uris.get(index)) + "}", 20);
                } catch (IOException error) {
                    lastError = McpManager.safeError(error);
                }
            }
        }
    }


