package com.tetherolide.ui.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Guards the bounded-render helpers behind the "Show full answer" control. */
class MarkdownTruncationTest {

    @Test
    void shortAnswerHasNoRemainder() {
        assertFalse(MarkdownRenderer.isTruncated("short"));
        assertEquals("", MarkdownRenderer.remainder("short"));
    }

    @Test
    void remainderStartsExactlyAfterTheCharacterBudget() {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < MarkdownRenderer.MAX_CHARACTERS + 7; index++) {
            builder.append('a');
        }
        String input = builder.toString();
        assertTrue(MarkdownRenderer.isTruncated(input));
        assertEquals(7, MarkdownRenderer.remainder(input).length());
        assertEquals("aaaaaaa", MarkdownRenderer.remainder(input));
    }

    @Test
    void normalizationHappensBeforeMeasuring() {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < MarkdownRenderer.MAX_CHARACTERS; index++) {
            builder.append('a');
        }
        String input = builder.toString() + "\r\n";
        assertTrue(MarkdownRenderer.isTruncated(input));
        assertEquals("\n", MarkdownRenderer.remainder(input));
    }
}
