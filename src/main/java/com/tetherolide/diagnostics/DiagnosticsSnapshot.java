package com.tetherolide.diagnostics;

/** Plain values shown by the diagnostics view. */
public class DiagnosticsSnapshot {

    private long heapUsedBytes;
    private long heapMaxBytes;
    private long processRssEstimateBytes;
    private String processRssStatus = "";
    private int threadCount;
    private int activeAgents;
    private long cachedTokens;
    private double cacheHitRate;
    private long uptimeMillis;
    private boolean databaseHealthy;
    private int activeStreams;
    private int providerAccountCount;
    private int discoveredModelCount;
    private int pluginCount;
    private int registeredToolCount;
    private long storageBytes;
    private int errorCount;
    private String lastError = "";
    private int schemaVersionCount;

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
}
