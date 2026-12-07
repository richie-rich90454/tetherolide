package com.tetherolide.harness;

/** Immutable snapshot of one harness session's resource use. */
public final class HarnessResourceUsage {

    private final String sessionId;
    private final long elapsedMillis;
    private final long cpuMillis;
    private final long outputChars;
    private final int eventCount;
    private final boolean wallClockExceeded;
    private final boolean cpuExceeded;
    private final boolean outputExceeded;
    private final boolean eventsExceeded;

    public HarnessResourceUsage(String sessionIdValue, long elapsedMillisValue,
            long cpuMillisValue, long outputCharsValue, int eventCountValue,
            boolean wallClockExceededValue, boolean cpuExceededValue,
            boolean outputExceededValue, boolean eventsExceededValue) {
        this.sessionId = sessionIdValue == null ? "" : sessionIdValue;
        this.elapsedMillis = elapsedMillisValue;
        this.cpuMillis = cpuMillisValue;
        this.outputChars = outputCharsValue;
        this.eventCount = eventCountValue;
        this.wallClockExceeded = wallClockExceededValue;
        this.cpuExceeded = cpuExceededValue;
        this.outputExceeded = outputExceededValue;
        this.eventsExceeded = eventsExceededValue;
    }

    public String getSessionId() {
        return sessionId;
    }

    public long getElapsedMillis() {
        return elapsedMillis;
    }

    public long getCpuMillis() {
        return cpuMillis;
    }

    public long getOutputChars() {
        return outputChars;
    }

    public int getEventCount() {
        return eventCount;
    }

    public boolean isWallClockExceeded() {
        return wallClockExceeded;
    }

    public boolean isCpuExceeded() {
        return cpuExceeded;
    }

    public boolean isOutputExceeded() {
        return outputExceeded;
    }

    public boolean isEventsExceeded() {
        return eventsExceeded;
    }

    public boolean isExceeded() {
        return wallClockExceeded || cpuExceeded || outputExceeded || eventsExceeded;
    }

    /** Bounded human-readable summary, safe to show in an error message. */
    public String describe() {
        StringBuilder detail = new StringBuilder();
        detail.append("session ").append(sessionId.length() > 64
            ? sessionId.substring(0, 64) : sessionId);
        detail.append(" elapsedMs=").append(elapsedMillis);
        detail.append(" cpuMs=").append(cpuMillis);
        detail.append(" outputChars=").append(outputChars);
        detail.append(" events=").append(eventCount);
        detail.append(" exceeded=");
        boolean first = true;
        if (wallClockExceeded) {
            detail.append("wall-clock");
            first = false;
        }
        if (cpuExceeded) {
            if (!first) {
                detail.append(",");
            }
            detail.append("cpu");
            first = false;
        }
        if (outputExceeded) {
            if (!first) {
                detail.append(",");
            }
            detail.append("output");
            first = false;
        }
        if (eventsExceeded) {
            if (!first) {
                detail.append(",");
            }
            detail.append("events");
        }
        String text = detail.toString();
        return text.length() > 512 ? text.substring(0, 512) : text;
    }
}
