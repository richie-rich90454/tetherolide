package com.tetherolide.diagnostics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cache expiry, invalid-reading rejection and probe output parsing. */
public class RssProbeTest {

    @Test
    public void freshReadingIsReusedWithoutAnotherProbe() {
        CountingSource source = new CountingSource(2048L);
        CachedRssProbe probe = new CachedRssProbe(source);

        assertEquals(2048L, probe.readBytes(1000L));
        assertEquals(2048L, probe.readBytes(5000L));
        assertEquals(1, source.readCount);
    }

    @Test
    public void readingExpiresAfterTenSeconds() {
        CountingSource source = new CountingSource(4096L);
        CachedRssProbe probe = new CachedRssProbe(source);

        assertEquals(4096L, probe.readBytes(1000L));
        assertEquals(4096L, probe.readBytes(10999L));
        assertEquals(1, source.readCount);
        assertEquals(4096L, probe.readBytes(11000L));
        assertEquals(2, source.readCount);
    }

    @Test
    public void negativeReadingIsRejectedAndRetried() {
        CountingSource source = new CountingSource(-1L);
        CachedRssProbe probe = new CachedRssProbe(source);

        assertEquals(-1L, probe.readBytes(1000L));
        assertEquals(-1L, probe.readBytes(2000L));
        assertEquals(2, source.readCount);
    }

    @Test
    public void successfulReadingReplacesARejectedOne() {
        SequenceSource source = new SequenceSource(-1L, 8192L);
        CachedRssProbe probe = new CachedRssProbe(source);

        assertEquals(-1L, probe.readBytes(1000L));
        assertEquals(8192L, probe.readBytes(2000L));
        assertEquals(8192L, probe.readBytes(3000L));
        assertEquals(2, source.readCount);
    }

    @Test
    public void workingSetTextIsParsedAndInvalidTextIsRejected() {
        assertEquals(134217728L, PlatformRssSource.parseWorkingSet64("134217728\r\n"));
        assertEquals(-1L, PlatformRssSource.parseWorkingSet64("-5"));
        assertEquals(-1L, PlatformRssSource.parseWorkingSet64("not a number"));
        assertEquals(-1L, PlatformRssSource.parseWorkingSet64(""));
    }

    @Test
    public void windowsWorkingSetProbeCanReadTheCurrentProcess() {
        assumeTrue(PlatformRssSource.isWindows());

        assertTrue(new PlatformRssSource().readRssBytes() > 0L,
            "The Windows probe should allow for PowerShell cold-start time");
    }

    private static final class CountingSource implements RssSource {
        private final long value;
        private int readCount;

        CountingSource(long valueValue) {
            this.value = valueValue;
        }

        public long readRssBytes() {
            readCount++;
            return value;
        }
    }

    private static final class SequenceSource implements RssSource {
        private final long first;
        private final long second;
        private int readCount;

        SequenceSource(long firstValue, long secondValue) {
            this.first = firstValue;
            this.second = secondValue;
        }

        public long readRssBytes() {
            readCount++;
            return readCount == 1 ? first : second;
        }
    }
}
