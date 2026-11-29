package com.tetherolide.tool;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Named thread that drains a process pipe into a bounded buffer. */
public final class OutputDrainer extends Thread {

    private static final int MAX_BYTES = 256 * 1024;

    private final InputStream source;
    private final ByteArrayOutputStream buffer;
    private boolean truncated;

    public OutputDrainer(InputStream sourceValue, String threadName) {
        super(threadName);
        this.source = sourceValue;
        this.buffer = new ByteArrayOutputStream();
        setDaemon(true);
    }

    public void run() {
        byte[] chunk = new byte[8192];
        try {
            int count = this.source.read(chunk);
            while (count != -1) {
                int room = MAX_BYTES - this.buffer.size();
                if (room > 0) {
                    this.buffer.write(chunk, 0, Math.min(count, room));
                }
                if (count > room) {
                    this.truncated = true;
                }
                count = this.source.read(chunk);
            }
        } catch (IOException error) {
            // why: a closed pipe during cancellation is not a tool failure
            this.truncated = true;
        }
    }

    public String text() {
        return new String(this.buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    public boolean isTruncated() {
        return this.truncated;
    }
}
