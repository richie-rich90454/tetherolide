package com.tetherolide.diagnostics;

/** Caches one RSS reading briefly so repeated samples do not relaunch the OS probe. */
public final class CachedRssProbe {

    public static final long CACHE_MILLIS = 10000L;

    private final RssSource source;
    private final long cacheMillis;
    private boolean hasReading;
    private long cachedBytes;
    private long readAtMillis;

    public CachedRssProbe(RssSource sourceValue) {
        this(sourceValue, CACHE_MILLIS);
    }

    public CachedRssProbe(RssSource sourceValue, long cacheMillisValue) {
        this.source = sourceValue;
        this.cacheMillis = cacheMillisValue;
    }

    /** Returns cached bytes while fresh, otherwise a new reading; negative means unavailable. */
    public synchronized long readBytes(long nowMillis) {
        if (hasReading && nowMillis - readAtMillis < cacheMillis) {
            return cachedBytes;
        }
        long measured = source.readRssBytes();
        if (measured < 0L) {
            // Why: a failed reading must be retried, never held as a valid cached value.
            hasReading = false;
            return measured;
        }
        cachedBytes = measured;
        readAtMillis = nowMillis;
        hasReading = true;
        return measured;
    }
}
