package com.tetherolide.diagnostics;

import com.tetherolide.agent.AgentCoordinator;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.storage.Database;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.sql.Connection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Structured application health snapshot; no credentials are ever included. */
public class Diagnostics {

    /** Bounds the in-memory error history so it cannot grow without limit. */
    public static final int ERROR_HISTORY_LIMIT = 10;

    private static final int MAX_ERROR_CHARS = 300;

    // Why: any of these markers means the text may carry a credential, so it is dropped.
    private static final String[] KEY_MARKERS = {
        "api_key", "apikey", "api-key", "secret", "token", "password", "passwd",
        "authorization", "bearer ", "credential", "private_key", "private-key",
        "access_key", "access-key", "client_secret", "client-secret", "client_id"
    };

    private final Database database;
    private final AgentCoordinator coordinator;
    private final CacheMetrics cacheMetrics;
    private final long startedAt;
    private final Object errorLock = new Object();
    private final ArrayDeque<String> recent = new ArrayDeque<String>();
    private volatile DiagnosticsSources sources;
    private int errorCount;
    private String lastError = "";

    public Diagnostics(Database databaseValue, AgentCoordinator coordinatorValue,
                       CacheMetrics cacheMetricsValue) {
        this(databaseValue, coordinatorValue, cacheMetricsValue, null);
    }

    public Diagnostics(Database databaseValue, AgentCoordinator coordinatorValue,
                       CacheMetrics cacheMetricsValue, DiagnosticsSources sourcesValue) {
        this.database = databaseValue;
        this.coordinator = coordinatorValue;
        this.cacheMetrics = cacheMetricsValue;
        this.sources = sourcesValue;
        this.startedAt = System.currentTimeMillis();
    }

    /** Wires live service counts after the composition root has built its services. */
    public void setSources(DiagnosticsSources value) {
        this.sources = value;
    }

    public DiagnosticsSnapshot sample() {
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        DiagnosticsSnapshot snapshot = new DiagnosticsSnapshot();
        snapshot.setHeapUsedBytes(memory.getHeapMemoryUsage().getUsed());
        snapshot.setHeapMaxBytes(memory.getHeapMemoryUsage().getMax());
        snapshot.setThreadCount(ManagementFactory.getThreadMXBean().getThreadCount());
        snapshot.setActiveAgents(coordinator == null ? 0 : coordinator.activeCount());
        snapshot.setCachedTokens(cacheMetrics == null ? 0 : cacheMetrics.getCachedTokens());
        snapshot.setCacheHitRate(cacheMetrics == null ? 0.0 : cacheMetrics.hitRate());
        snapshot.setUptimeMillis(System.currentTimeMillis() - startedAt);
        snapshot.setDatabaseHealthy(databaseHealthy());
        snapshot.setProcessRssEstimateBytes(estimateRss());
        fillSourceValues(snapshot);
        fillErrorValues(snapshot);
        return snapshot;
    }

    private void fillSourceValues(DiagnosticsSnapshot snapshot) {
        DiagnosticsSources current = this.sources;
        if (current == null) {
            return;
        }
        try {
            snapshot.setActiveStreams(current.activeStreamCount());
            snapshot.setProviderAccountCount(current.providerAccountCount());
            snapshot.setDiscoveredModelCount(current.discoveredModelCount());
            snapshot.setPluginCount(current.pluginCount());
            snapshot.setRegisteredToolCount(current.registeredToolCount());
            snapshot.setStorageBytes(current.storageBytes());
            snapshot.setSchemaVersionCount(current.schemaVersionCount());
        } catch (RuntimeException error) {
            // Why: a failing source must not stop the rest of the health snapshot.
        }
    }

    private void fillErrorValues(DiagnosticsSnapshot snapshot) {
        synchronized (this.errorLock) {
            snapshot.setErrorCount(this.errorCount);
            snapshot.setLastError(this.lastError);
        }
    }

    /** Records a sanitized error message; credential-bearing text is dropped entirely. */
    public void recordError(String message) {
        if (message == null || message.trim().length() == 0) {
            return;
        }
        String lowered = message.toLowerCase(Locale.ROOT);
        for (int index = 0; index < KEY_MARKERS.length; index++) {
            if (lowered.indexOf(KEY_MARKERS[index]) >= 0) {
                return;
            }
        }
        String stored = message.length() > MAX_ERROR_CHARS
            ? message.substring(0, MAX_ERROR_CHARS) : message;
        synchronized (this.errorLock) {
            this.recent.addLast(stored);
            while (this.recent.size() > ERROR_HISTORY_LIMIT) {
                this.recent.removeFirst();
            }
            this.errorCount++;
            this.lastError = stored;
        }
    }

    /** Returns a copy of the most recent sanitized messages, newest last. */
    public List<String> recentErrors() {
        synchronized (this.errorLock) {
            return new ArrayList<String>(this.recent);
        }
    }

    private boolean databaseHealthy() {
        if (database == null) {
            return false;
        }
        try {
            Connection connection = database.connection();
            try {
                return connection.isValid(2);
            } finally {
                connection.close();
            }
        } catch (Exception error) {
            return false;
        }
    }

    private long estimateRss() {
        java.nio.file.Path status = java.nio.file.Paths.get("/proc/self/statm");
        if (java.nio.file.Files.isReadable(status)) {
            try {
                String line = new String(java.nio.file.Files.readAllBytes(status),
                    java.nio.charset.StandardCharsets.UTF_8).trim();
                String[] parts = line.split(" ");
                if (parts.length > 1) {
                    return Long.parseLong(parts[1]) * 4096L;
                }
            } catch (Exception error) {
                return 0L;
            }
        }
        return 0L;
    }
}
