package com.tetherolide.provider;

import java.io.IOException;
import java.io.InputStream;

/** Reads named SSE events with a bounded per-line buffer. */
public final class SseEventReader {

    private final BoundedLineReader lines;

    public SseEventReader(InputStream source) {
        this.lines = new BoundedLineReader(source);
    }

    /** Returns null at end of stream. */
    public SseEvent nextEvent() throws IOException {
        String eventType = "message";
        StringBuilder data = new StringBuilder();
        boolean hasData = false;
        while (true) {
            String line = lines.readLine();
            if (line == null) {
                if (hasData) {
                    return new SseEvent(eventType, data.toString());
                }
                return null;
            }
            if (line.length() == 0) {
                if (hasData) {
                    return new SseEvent(eventType, data.toString());
                }
                continue;
            }
            if (line.charAt(0) == ':') {
                continue;
            }
            int colon = line.indexOf(':');
            String name = colon < 0 ? line : line.substring(0, colon);
            String value = colon < 0 ? "" : line.substring(colon + 1);
            if (value.startsWith(" ")) {
                value = value.substring(1);
            }
            if ("event".equals(name)) {
                eventType = value;
            } else if ("data".equals(name)) {
                if (hasData) {
                    data.append('\n');
                }
                data.append(value);
                hasData = true;
            }
        }
    }
}
