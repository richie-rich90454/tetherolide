package com.tetherolide.provider;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;

/** Bounded UTF-8 line reader used by both SSE and NDJSON streams. */
final class BoundedLineReader {

    static final int MAX_LINE_BYTES = 256 * 1024;

    private static final int BUFFER_BYTES = 8192;

    private final PushbackInputStream input;
    private final int limit;

    BoundedLineReader(InputStream source) {
        this(source, MAX_LINE_BYTES);
    }

    BoundedLineReader(InputStream source, int maxBytes) {
        // why: buffer the underlying stream so a line is not read one byte per call
        this.input = new PushbackInputStream(new BufferedInputStream(source, BUFFER_BYTES), 8);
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
                    return null; // why: end of input before any byte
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
