package com.tetherolide.diagnostics;

import java.util.ArrayList;
import java.util.List;

/** Plain values shown by the diagnostics view. */
public class DiagnosticsSnapshot {

    /** Count sentinel for a value no source could measure. */
    public static final int UNKNOWN_COUNT = -1;

    private long heapUsedBytes;
    private long heapMaxBytes;
    private long processRssEstimateBytes;
    private String processRssStatus = "";
    private long nativeMemoryBytes;
    private String nativeMemoryStatus = "";
    private int threadCount;
    private int activeAgents;
    private int agentQueuedCount = UNKNOWN_COUNT;
    private int agentRunningCount = UNKNOWN_COUNT;
    private int agentWaitingCount = UNKNOWN_COUNT;
    private int agentFailedCount = UNKNOWN_COUNT;
    private long cachedTokens;
    private double cacheHitRate;
    private long uptimeMillis;
    private boolean databaseHealthy;
    private int activeStreams;
    private int providerAccountCount;
    private List<String> providerHealthLines = new ArrayList<String>();
    private String providerHealthStatus = "";
    private int discoveredModelCount;
    private int pluginCount;
    private int pluginRegisteredCount = UNKNOWN_COUNT;
    private int pluginStartedCount = UNKNOWN_COUNT;
    private int pluginFailedCount = UNKNOWN_COUNT;
    private int registeredToolCount;
    private long storageBytes;
    private String searchIndexStatus = "";
    private long searchDocumentCount = -1L;
    private int errorCount;
    private String lastError = "";
    private int schemaVersionCount;
    private String databaseEncryptionStatus = "";

    public long getHeapUsedBytes() {
        return heapUsedBytes;
    }

    public void setHeapUsedBytes(long value) {
        this.heapUsedBytes = value;
    }

    public long getHeapMaxBytes() {
        return heapMaxBytes;
    }

    public void setHeapMaxBytes(long value) {
        this.heapMaxBytes = value;
    }

    public long getProcessRssEstimateBytes() {
        return processRssEstimateBytes;
    }

    public void setProcessRssEstimateBytes(long value) {
        this.processRssEstimateBytes = value;
    }

    public String getProcessRssStatus() {
        return processRssStatus;
    }

    public void setProcessRssStatus(String value) {
        this.processRssStatus = value == null ? "" : value;
    }

    public long getNativeMemoryBytes() {
        return nativeMemoryBytes;
    }

    public void setNativeMemoryBytes(long value) {
        this.nativeMemoryBytes = value;
    }

    /** Why native memory is approximate or unavailable; empty when it was measured. */
    public String getNativeMemoryStatus() {
        return nativeMemoryStatus;
    }

    public void setNativeMemoryStatus(String value) {
        this.nativeMemoryStatus = value == null ? "" : value;
    }

    public int getThreadCount() {
        return threadCount;
    }

    public void setThreadCount(int value) {
        this.threadCount = value;
    }

    public int getActiveAgents() {
        return activeAgents;
    }

    public void setActiveAgents(int value) {
        this.activeAgents = value;
    }

    public int getAgentQueuedCount() {
        return agentQueuedCount;
    }

    public void setAgentQueuedCount(int value) {
        this.agentQueuedCount = value;
    }

    public int getAgentRunningCount() {
        return agentRunningCount;
    }

    public void setAgentRunningCount(int value) {
        this.agentRunningCount = value;
    }

    public int getAgentWaitingCount() {
        return agentWaitingCount;
    }

    public void setAgentWaitingCount(int value) {
        this.agentWaitingCount = value;
    }

    public int getAgentFailedCount() {
        return agentFailedCount;
    }

    public void setAgentFailedCount(int value) {
        this.agentFailedCount = value;
    }

    public long getCachedTokens() {
        return cachedTokens;
    }

    public void setCachedTokens(long value) {
        this.cachedTokens = value;
    }

    public double getCacheHitRate() {
        return cacheHitRate;
    }

    public void setCacheHitRate(double value) {
        this.cacheHitRate = value;
    }

    public long getUptimeMillis() {
        return uptimeMillis;
    }

    public void setUptimeMillis(long value) {
        this.uptimeMillis = value;
    }

    public boolean isDatabaseHealthy() {
        return databaseHealthy;
    }

    public void setDatabaseHealthy(boolean value) {
        this.databaseHealthy = value;
    }

    public int getActiveStreams() {
        return activeStreams;
    }

    public void setActiveStreams(int value) {
        this.activeStreams = value;
    }

    public int getProviderAccountCount() {
        return providerAccountCount;
    }

    public void setProviderAccountCount(int value) {
        this.providerAccountCount = value;
    }

    /** One sanitized line per provider account; empty when no source is wired. */
    public List<String> getProviderHealthLines() {
        return new ArrayList<String>(providerHealthLines);
    }

    public void setProviderHealthLines(List<String> values) {
        this.providerHealthLines = new ArrayList<String>();
        if (values == null) {
            return;
        }
        for (int index = 0; index < values.size(); index++) {
            String value = values.get(index);
            if (value != null) {
                this.providerHealthLines.add(value);
            }
        }
    }

    /** "known", "none" or "unavailable"; the view maps anything else to Unknown. */
    public String getProviderHealthStatus() {
        return providerHealthStatus;
    }

    public void setProviderHealthStatus(String value) {
        this.providerHealthStatus = value == null ? "" : value;
    }

    public int getDiscoveredModelCount() {
        return discoveredModelCount;
    }

    public void setDiscoveredModelCount(int value) {
        this.discoveredModelCount = value;
    }

    public int getPluginCount() {
        return pluginCount;
    }

    public void setPluginCount(int value) {
        this.pluginCount = value;
    }

    public int getPluginRegisteredCount() {
        return pluginRegisteredCount;
    }

    public void setPluginRegisteredCount(int value) {
        this.pluginRegisteredCount = value;
    }

    public int getPluginStartedCount() {
        return pluginStartedCount;
    }

    public void setPluginStartedCount(int value) {
        this.pluginStartedCount = value;
    }

    public int getPluginFailedCount() {
        return pluginFailedCount;
    }

    public void setPluginFailedCount(int value) {
        this.pluginFailedCount = value;
    }

    public int getRegisteredToolCount() {
        return registeredToolCount;
    }

    public void setRegisteredToolCount(int value) {
        this.registeredToolCount = value;
    }

    public long getStorageBytes() {
        return storageBytes;
    }

    public void setStorageBytes(long value) {
        this.storageBytes = value;
    }

    /** Empty when no search/index source is wired. */
    public String getSearchIndexStatus() {
        return searchIndexStatus;
    }

    public void setSearchIndexStatus(String value) {
        this.searchIndexStatus = value == null ? "" : value;
    }

    /** Indexed document count, or -1 when unknown. */
    public long getSearchDocumentCount() {
        return searchDocumentCount;
    }

    public void setSearchDocumentCount(long value) {
        this.searchDocumentCount = value;
    }

    public int getErrorCount() {
        return errorCount;
    }

    public void setErrorCount(int value) {
        this.errorCount = value;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String value) {
        this.lastError = value == null ? "" : value;
    }

    public int getSchemaVersionCount() {
        return schemaVersionCount;
    }

    public void setSchemaVersionCount(int value) {
        this.schemaVersionCount = value;
    }

    /** Encryption status line; never contains key material. */
    public String getDatabaseEncryptionStatus() {
        return databaseEncryptionStatus;
    }

    public void setDatabaseEncryptionStatus(String value) {
        this.databaseEncryptionStatus = value == null ? "" : value;
    }
}
