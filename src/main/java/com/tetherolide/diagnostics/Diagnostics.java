package com.tetherolide.diagnostics;

import com.tetherolide.agent.AgentCoordinator;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.storage.Database;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.sql.Connection;

/** Structured application health snapshot; no credentials are ever included. */
public class Diagnostics {

    private final Database database;
    private final AgentCoordinator coordinator;
    private final CacheMetrics cacheMetrics;
    private final long startedAt;

    public Diagnostics(Database databaseValue, AgentCoordinator coordinatorValue,
                       CacheMetrics cacheMetricsValue) {
        this.database = databaseValue;
        this.coordinator = coordinatorValue;
        this.cacheMetrics = cacheMetricsValue;
        this.startedAt = System.currentTimeMillis();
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
        return snapshot;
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
