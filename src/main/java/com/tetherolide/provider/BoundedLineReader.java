package com.tetherolide.provider;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;

/** Bounded UTF-8 line reader used by both SSE and NDJSON streams. */
final class BoundedLineReader {

    static final int MAX_LINE_BYTES = 256 * 1024;

    private final PushbackInputStream input;
    private final int limit;

    BoundedLineReader(InputStream source) {
        this(source, MAX_LINE_BYTES);
    }

    BoundedLineReader(InputStream source, int maxBytes) {
        this.input = new PushbackInputStream(source, 8);
        this.limit = maxBytes;
    }

    /** Returns null at end of stream; an oversized line is an error. */
    String readLine() throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(128);
        boolean sawByte = false;
        while (true) {
            int current = input.read();
            if (current < 0) {
                if (!sawByte) {
                    return null;
                }
                return line.toString("UTF-8");
            }
            sawByte = true;
            if (current == '\n') {
                return line.toString("UTF-8");
            }
            if (current == '\r') {
                int following = input.read();
                if (following != '\n' && following >= 0) {
                    input.unread(following);
                }
                return line.toString("UTF-8");
            }
            if (line.size() >= limit) {
                throw new IOException("Line exceeds " + limit + " bytes");
            }
            line.write(current);
        }
    }
}
