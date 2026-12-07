package com.tetherolide.tool;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Wraps a process pipe so a drainer can forward output to a live sink.
 * Forwarding is capped at the same 256 KiB budget as the drainer buffer.
 */
public final class MonitoringInputStream extends InputStream {

    public static final int MAX_FORWARDED = 256 * 1024;

    private final InputStream source;
    private final boolean errorStream;
    private final OutputSink sink;
    private int forwarded;

    public MonitoringInputStream(InputStream sourceValue, boolean errorStreamValue,
            OutputSink sinkValue) {
        this.source = sourceValue;
        this.errorStream = errorStreamValue;
        this.sink = sinkValue;
    }

    public int read() throws IOException {
        int value = this.source.read();
        if (value >= 0 && this.sink != null && this.forwarded < MAX_FORWARDED) {
            this.forwarded = this.forwarded + 1;
            byte[] single = {(byte) value};
            deliver(single, 0, 1);
        }
        return value;
    }

    public int read(byte[] buffer, int offset, int length) throws IOException {
        int count = this.source.read(buffer, offset, length);
        if (count > 0 && this.sink != null && this.forwarded < MAX_FORWARDED) {
            int allowed = Math.min(count, MAX_FORWARDED - this.forwarded);
            this.forwarded = this.forwarded + allowed;
            deliver(buffer, offset, allowed);
        }
        return count;
    }

    private void deliver(byte[] buffer, int offset, int length) {
        String text = new String(buffer, offset, length, StandardCharsets.UTF_8);
        try {
            this.sink.onOutput(this.errorStream, text);
        } catch (RuntimeException error) {
            // why: a failing observer must not stop the pipe from draining
            this.forwarded = MAX_FORWARDED;
        }
    }

    public void close() throws IOException {
        this.source.close();
    }
}
