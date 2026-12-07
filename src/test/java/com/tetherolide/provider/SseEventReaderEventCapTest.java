package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Guards the total per-event cap that spans many data lines. */
class SseEventReaderEventCapTest {

    private static final int LINE_CHARS = 1000;

    @Test
    void acceptsAnEventJustUnderTheCap() throws IOException {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < 100; index++) {
            text.append("data: ").append(chunk()).append('\n');
        }
        text.append('\n');
        SseEventReader reader = new SseEventReader(
                new ByteArrayInputStream(text.toString().getBytes(StandardCharsets.UTF_8)));
        String data = reader.nextEvent().getData();
        assertEquals(100 * LINE_CHARS + 99, data.length());
    }

    @Test
    void rejectsAnEventWhoseDataLinesExceedTheCap() {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < 300; index++) {
            text.append("data: ").append(chunk()).append('\n');
        }
        text.append('\n');
        final SseEventReader reader = new SseEventReader(new ByteArrayInputStream(
                text.toString().getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, new Executable() {
            public void execute() throws Throwable {
                reader.nextEvent();
            }
        });
    }

    private String chunk() {
        char[] value = new char[LINE_CHARS];
        Arrays.fill(value, 'x');
        return new String(value);
    }
}
