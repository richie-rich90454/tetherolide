package com.tetherolide.diagnostics;

import com.tetherolide.agent.AgentCoordinator;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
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
    private static final int MAX_HEALTH_LINES = 32;
    private static final int MAX_HEALTH_CHARS = 200;
    private static final int AGENT_SAMPLE_LIMIT = 50;
    private static final long DETAIL_CACHE_MILLIS = 10000L;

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
    private final CachedRssProbe rssProbe = new CachedRssProbe(new PlatformRssSource());
    private final Object agentLock = new Object();
    private volatile DiagnosticsSources sources;
    private int errorCount;
    private String lastError = "";
    private int agentQueued = DiagnosticsSnapshot.UNKNOWN_COUNT;
    private int agentRunning = DiagnosticsSnapshot.UNKNOWN_COUNT;
    private int agentWaiting = DiagnosticsSnapshot.UNKNOWN_COUNT;
    private int agentFailed = DiagnosticsSnapshot.UNKNOWN_COUNT;
    private long agentCountsAt;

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
        fillRss(snapshot);
        fillNativeMemory(snapshot);
        fillAgentStates(snapshot);
        fillSourceValues(snapshot);
        fillErrorValues(snapshot);
        return snapshot;
    }

    private void fillSourceValues(DiagnosticsSnapshot snapshot) {
        DiagnosticsSources current = this.sources;
        if (current == null) {
            snapshot.setProviderHealthStatus("unavailable");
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
            snapshot.setDatabaseEncryptionStatus(current.databaseEncryptionStatus());
        } catch (RuntimeException error) {
            // Why: a failing source must not stop the rest of the health snapshot.
        }
        try {
            fillProviderHealth(snapshot, current);
            snapshot.setPluginRegisteredCount(current.pluginRegisteredCount());
            snapshot.setPluginStartedCount(current.pluginStartedCount());
            snapshot.setPluginFailedCount(current.pluginFailedCount());
            snapshot.setSearchIndexStatus(current.searchIndexStatus());
            snapshot.setSearchDocumentCount(current.searchDocumentCount());
        } catch (RuntimeException error) {
            snapshot.setProviderHealthStatus("unavailable");
        }
    }

    private void fillProviderHealth(DiagnosticsSnapshot snapshot, DiagnosticsSources current) {
        List<String> lines = current.providerHealthLines();
        if (lines == null) {
            snapshot.setProviderHealthStatus("unavailable");
            return;
        }
        ArrayList<String> safe = new ArrayList<String>();
        for (int index = 0; index < lines.size() && safe.size() < MAX_HEALTH_LINES; index++) {
            String line = sanitizeLine(lines.get(index));
            if (line != null) {
                safe.add(line.length() > MAX_HEALTH_CHARS
                    ? line.substring(0, MAX_HEALTH_CHARS) : line);
            }
        }
        snapshot.setProviderHealthLines(safe);
        snapshot.setProviderHealthStatus(safe.isEmpty() ? "none" : "known");
    }

    private void fillNativeMemory(DiagnosticsSnapshot snapshot) {
        try {
            long used = ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage().getUsed();
            if (used >= 0L) {
                snapshot.setNativeMemoryBytes(used);
                snapshot.setNativeMemoryStatus("");
            } else {
                snapshot.setNativeMemoryBytes(0L);
                snapshot.setNativeMemoryStatus("unavailable");
            }
        } catch (RuntimeException error) {
            snapshot.setNativeMemoryBytes(0L);
            snapshot.setNativeMemoryStatus("unavailable");
        }
    }

    /** Counts recent runs by state; bounded to a small sample and cached for ten seconds. */
    private void fillAgentStates(DiagnosticsSnapshot snapshot) {
        if (coordinator == null) {
            return;
        }
        synchronized (agentLock) {
            long now = System.currentTimeMillis();
            if (agentCountsAt == 0L || now - agentCountsAt >= DETAIL_CACHE_MILLIS) {
                countAgentStates();
                agentCountsAt = now;
            }
            snapshot.setAgentQueuedCount(agentQueued);
            snapshot.setAgentRunningCount(agentRunning);
            snapshot.setAgentWaitingCount(agentWaiting);
            snapshot.setAgentFailedCount(agentFailed);
        }
    }

    private void countAgentStates() {
        int queued = 0;
        int running = 0;
        int waiting = 0;
        int failed = 0;
        try {
            List<AgentRun> runs = coordinator.recentRuns(AGENT_SAMPLE_LIMIT);
            for (int index = 0; index < runs.size(); index++) {
                AgentState state = runs.get(index).getState();
                if (state == null) {
                    continue;
                }
                if (state == AgentState.CREATED || state == AgentState.QUEUED) {
                    queued++;
                } else if (state == AgentState.PLANNING || state == AgentState.EXECUTING) {
                    running++;
                } else if (state == AgentState.WAITING_FOR_MODEL
                        || state == AgentState.WAITING_FOR_APPROVAL
                        || state == AgentState.PAUSED) {
                    waiting++;
                } else if (state == AgentState.FAILED || state == AgentState.CANCELLED) {
                    failed++;
                }
            }
            agentQueued = queued;
            agentRunning = running;
            agentWaiting = waiting;
            agentFailed = failed;
        } catch (RuntimeException error) {
            // Why: an unreadable store is reported as unknown, never as zero.
            agentQueued = DiagnosticsSnapshot.UNKNOWN_COUNT;
            agentRunning = DiagnosticsSnapshot.UNKNOWN_COUNT;
            agentWaiting = DiagnosticsSnapshot.UNKNOWN_COUNT;
            agentFailed = DiagnosticsSnapshot.UNKNOWN_COUNT;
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
        String stored = sanitizeLine(message);
        if (stored == null) {
            return;
        }
        if (stored.length() > MAX_ERROR_CHARS) {
            stored = stored.substring(0, MAX_ERROR_CHARS);
        }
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

    private void fillRss(DiagnosticsSnapshot snapshot) {
        long bytes = rssProbe.readBytes(System.currentTimeMillis());
        if (bytes > 0L) {
            snapshot.setProcessRssEstimateBytes(bytes);
            snapshot.setProcessRssStatus("");
        } else {
            snapshot.setProcessRssEstimateBytes(0L);
            snapshot.setProcessRssStatus(PlatformRssSource.isWindows()
                ? "Windows probe failed" : "no supported source");
        }
    }

    /** Returns a trimmed copy, or null when empty or credential-bearing. */
    private String sanitizeLine(String message) {
        if (message == null || message.trim().length() == 0) {
            return null;
        }
        String lowered = message.toLowerCase(Locale.ROOT);
        for (int index = 0; index < KEY_MARKERS.length; index++) {
            if (lowered.indexOf(KEY_MARKERS[index]) >= 0) {
                return null; // why: a message with a key marker is not safe to show
            }
        }
        return message.trim();
    }
}
