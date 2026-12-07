package com.tetherolide.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Verifies buffered reads keep the exact byte bound and CR pushback behavior. */
class BoundedLineReaderTest {

    @Test
    void readsALongLineAcrossBufferBoundaries() throws IOException {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < 100000; index++) {
            text.append((char) ('a' + index % 26));
        }
        text.append('\n');
        BoundedLineReader reader = new BoundedLineReader(
                new ByteArrayInputStream(text.toString().getBytes(StandardCharsets.UTF_8)));
        assertEquals(text.substring(0, text.length() - 1), reader.readLine());
        assertNull(reader.readLine());
    }

    @Test
    void acceptsExactlyTheLimitAndRejectsOneMoreByte() throws IOException {
        BoundedLineReader exact = new BoundedLineReader(
                new ByteArrayInputStream("12345\n".getBytes(StandardCharsets.UTF_8)), 5);
        assertEquals("12345", exact.readLine());

        final BoundedLineReader oversized = new BoundedLineReader(
                new ByteArrayInputStream("123456\n".getBytes(StandardCharsets.UTF_8)), 5);
        assertThrows(IOException.class, new Executable() {
            public void execute() throws Throwable {
                oversized.readLine();
            }
        });
    }

    @Test
    void unreadByteAfterCarriageReturnIsKept() throws IOException {
        BoundedLineReader reader = new BoundedLineReader(new ByteArrayInputStream(
                "\rX\nY\n".getBytes(StandardCharsets.UTF_8)));
        assertEquals("", reader.readLine());
        assertEquals("X", reader.readLine());
        assertEquals("Y", reader.readLine());
        assertNull(reader.readLine());
    }
}
