package com.tetherolide.diagnostics;

/** Plain values shown by the diagnostics view. */
public class DiagnosticsSnapshot {

    private long heapUsedBytes;
    private long heapMaxBytes;
    private long processRssEstimateBytes;
    private int threadCount;
    private int activeAgents;
    private long cachedTokens;
    private double cacheHitRate;
    private long uptimeMillis;
    private boolean databaseHealthy;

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
}
