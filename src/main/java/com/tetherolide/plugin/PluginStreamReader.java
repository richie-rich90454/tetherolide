package com.tetherolide.plugin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Named runnable that drains a plugin pipe with bounded lines and buffers. */
final class PluginStreamReader implements Runnable {

    static final int MAX_LINE_BYTES = 64 * 1024;
    private static final int MAX_TAIL_CHARS = 256 * 1024;

    private final InputStream source;
    private final boolean responseChannel;
    private final PluginLineListener listener;
    private final ByteArrayOutputStream line;
    private final StringBuilder tail;
    private boolean truncated;

    PluginStreamReader(InputStream sourceValue, boolean responses, PluginLineListener lineListener) {
        this.source = sourceValue;
        this.responseChannel = responses;
        this.listener = lineListener;
        this.line = new ByteArrayOutputStream();
        this.tail = new StringBuilder();
    }

    public void run() {
        byte[] chunk = new byte[4096];
        try {
            int count = source.read(chunk);
            while (count != -1 && !Thread.currentThread().isInterrupted()) {
                for (int index = 0; index < count; index++) {
                    byte current = chunk[index];
                    if (current == '\n') {
                        emitLine();
                    } else if (line.size() < MAX_LINE_BYTES) {
                        line.write(current);
                    } else {
                        truncated = true; // why: oversized lines never enter memory
                    }
                }
                count = source.read(chunk);
            }
        } catch (IOException error) {
            truncated = true; // why: a closed pipe during shutdown is not a protocol error
        } finally {
            emitLine();
        }
    }

    String tailText() {
        return tail.toString();
    }

    boolean isTruncated() {
        return truncated;
    }

    private void emitLine() {
        if (line.size() == 0) {
            return;
        }
        String text = new String(line.toByteArray(), StandardCharsets.UTF_8);
        line.reset();
        appendTail(text);
        if (responseChannel && listener != null) {
            listener.onLine(text);
        }
    }

    private void appendTail(String text) {
        int room = MAX_TAIL_CHARS - tail.length();
        if (room <= 0) {
            truncated = true;
            return;
        }
        if (text.length() > room) {
            tail.append(text, 0, room);
            truncated = true;
        } else {
            tail.append(text);
        }
    }
}
