package com.tetherolide.usage;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies the inclusive lower bounds of the usage time windows. */
public final class UsageTimeRangeTest {

    private static final long DAY = 24L * 60L * 60L * 1000L;

    @Test
    public void allTimeIsUnbounded() {
        Assertions.assertEquals(0L, UsageTimeRange.ALL.sinceMillis(123456789L));
    }

    @Test
    public void rollingWindowsSubtractTheirSpan() {
        long now = 1700000000000L;
        Assertions.assertEquals(now - 7L * DAY,
            UsageTimeRange.LAST_7_DAYS.sinceMillis(now));
        Assertions.assertEquals(now - 30L * DAY,
            UsageTimeRange.LAST_30_DAYS.sinceMillis(now));
    }

    @Test
    public void todayStartsAtLocalMidnightAndNeverExceedsNow() {
        long now = 1700000000000L;
        long since = UsageTimeRange.TODAY.sinceMillis(now);
        Assertions.assertTrue(since <= now);
        Assertions.assertTrue(now - since < DAY);
        Assertions.assertEquals(0L, since % 1000L);
    }
}
