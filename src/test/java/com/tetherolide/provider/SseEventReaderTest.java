package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class SseEventReaderTest {

    @Test
    void decodesNamedEventsAndSkipsComments() throws IOException {
        String text = ": keepalive\nevent: content_block_delta\ndata: {\"type\":\"text_delta\"}\n\n"
                + "data: second\n\ndata: [DONE]\n\n";
        SseEventReader reader = new SseEventReader(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
        SseEvent first = reader.nextEvent();
        assertEquals("content_block_delta", first.getType());
        assertEquals("{\"type\":\"text_delta\"}", first.getData());
        assertEquals("second", reader.nextEvent().getData());
        assertEquals("[DONE]", reader.nextEvent().getData());
        assertNull(reader.nextEvent());
    }

    @Test
    void joinsMultipleDataLines() throws IOException {
        String text = "data: one\ndata: two\n\n";
        SseEventReader reader = new SseEventReader(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
        assertEquals("one\ntwo", reader.nextEvent().getData());
    }

    @Test
    void rejectsOversizedLine() {
        byte[] oversized = new byte[300 * 1024];
        Arrays.fill(oversized, (byte) 'x');
        StringBuilder text = new StringBuilder();
        text.append(new String(oversized, StandardCharsets.ISO_8859_1)).append("\n\n");
        final SseEventReader reader = new SseEventReader(new ByteArrayInputStream(
                text.toString().getBytes(StandardCharsets.ISO_8859_1)));
        Executable read = new Executable() {
            public void execute() throws Throwable {
                reader.nextEvent();
            }
        };
        assertThrows(IOException.class, read);
    }
}
