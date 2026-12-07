package com.tetherolide.harness;

/** Configurable per-session resource limits. A limit of zero or less is unlimited. */
public class HarnessResourceBudget {

    public static final long DEFAULT_MAX_WALL_CLOCK_MILLIS = 600000L;
    public static final long DEFAULT_MAX_CPU_MILLIS = 0L;
    public static final long DEFAULT_MAX_OUTPUT_CHARS = 262144L;
    public static final int DEFAULT_MAX_EVENTS = 10000;

    private long maxWallClockMillis;
    private long maxCpuMillis;
    private long maxOutputChars;
    private int maxEvents;

    public HarnessResourceBudget() {
        this.maxWallClockMillis = DEFAULT_MAX_WALL_CLOCK_MILLIS;
        this.maxCpuMillis = DEFAULT_MAX_CPU_MILLIS;
        this.maxOutputChars = DEFAULT_MAX_OUTPUT_CHARS;
        this.maxEvents = DEFAULT_MAX_EVENTS;
    }

    public long getMaxWallClockMillis() {
        return maxWallClockMillis;
    }

    public void setMaxWallClockMillis(long value) {
        this.maxWallClockMillis = value;
    }

    public long getMaxCpuMillis() {
        return maxCpuMillis;
    }

    public void setMaxCpuMillis(long value) {
        this.maxCpuMillis = value;
    }

    public long getMaxOutputChars() {
        return maxOutputChars;
    }

    public void setMaxOutputChars(long value) {
        this.maxOutputChars = value;
    }

    public int getMaxEvents() {
        return maxEvents;
    }

    public void setMaxEvents(int value) {
        this.maxEvents = value;
    }
}
