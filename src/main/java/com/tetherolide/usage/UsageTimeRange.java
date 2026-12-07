package com.tetherolide.usage;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** The time windows offered by the usage page. */
public enum UsageTimeRange {

    TODAY("Today"),
    LAST_7_DAYS("Last 7 days"),
    LAST_30_DAYS("Last 30 days"),
    ALL("All time");

    private static final long DAY_MILLIS = 24L * 60L * 60L * 1000L;

    private final String label;

    UsageTimeRange(String labelValue) {
        this.label = labelValue;
    }

    public String getLabel() {
        return label;
    }

    /** Inclusive lower bound in epoch milliseconds; ALL is unbounded. */
    public long sinceMillis(long now) {
        if (this == TODAY) {
            LocalDate date = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate();
            return date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        }
        if (this == LAST_7_DAYS) {
            return now - 7L * DAY_MILLIS;
        }
        if (this == LAST_30_DAYS) {
            return now - 30L * DAY_MILLIS;
        }
        return 0L;
    }

    public String toString() {
        return label;
    }
}
