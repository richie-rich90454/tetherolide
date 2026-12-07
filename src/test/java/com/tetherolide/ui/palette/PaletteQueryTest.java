package com.tetherolide.ui.palette;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Normalization and length bounds applied to palette query text. */
public final class PaletteQueryTest {

    @Test
    public void nullAndBlankAreInvalid() {
        Assertions.assertFalse(PaletteQuery.isValid(null));
        Assertions.assertFalse(PaletteQuery.isValid(""));
        Assertions.assertFalse(PaletteQuery.isValid("   \t "));
        Assertions.assertEquals("", PaletteQuery.normalize(null));
    }

    @Test
    public void textIsLowercasedAndWhitespaceCollapsed() {
        Assertions.assertEquals("open settings",
            PaletteQuery.normalize("  Open   Settings  "));
        Assertions.assertTrue(PaletteQuery.isValid("x"));
    }

    @Test
    public void longTextIsTruncatedToTheBound() {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < PaletteQuery.MAX_LENGTH + 50; index++) {
            builder.append('a');
        }
        String normalized = PaletteQuery.normalize(builder.toString());
        Assertions.assertEquals(PaletteQuery.MAX_LENGTH, normalized.length());
    }
}
