package com.tetherolide.ui.components;

import java.util.Locale;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class TextFormatTest {

    @Test
    void truncateKeepsShortTextAndHandlesNull() {
        Assertions.assertEquals("", TextFormat.truncate(null, 10));
        Assertions.assertEquals("", TextFormat.truncate("text", 0));
        Assertions.assertEquals("short", TextFormat.truncate("short", 10));
    }

    @Test
    void truncateAddsEllipsisPastTheLimit() {
        String cut = TextFormat.truncate("abcdefghij", 4);
        Assertions.assertEquals("abcd...", cut);
    }

    @Test
    void truncateNeverSplitsASurrogatePair() {
        // Two code points: "a" then one emoji (a surrogate pair).
        String cut = TextFormat.truncate("a\uD83D\uDE00b\uD83D\uDE00", 2);
        Assertions.assertEquals("a\uD83D\uDE00...", cut);
        for (int index = 0; index < cut.length(); index++) {
            char current = cut.charAt(index);
            if (Character.isHighSurrogate(current)) {
                Assertions.assertTrue(Character.isLowSurrogate(cut.charAt(index + 1)));
            }
        }
    }

    @Test
    void pluralMatchesTheCount() {
        Assertions.assertEquals("0 requests", TextFormat.plural(0, "request", "requests"));
        Assertions.assertEquals("1 request", TextFormat.plural(1, "request", "requests"));
        Assertions.assertEquals("2 requests", TextFormat.plural(2, "request", "requests"));
    }

    @Test
    void percentClampsAndUsesTheLocaleSeparator() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.US);
            Assertions.assertEquals("12.5%", TextFormat.percent(0.125));
            Assertions.assertEquals("0.0%", TextFormat.percent(-1.0));
            Assertions.assertEquals("100.0%", TextFormat.percent(2.0));
            Assertions.assertEquals("0.0%", TextFormat.percent(Double.NaN));
            Locale.setDefault(Locale.GERMANY);
            Assertions.assertTrue(TextFormat.percent(0.125).startsWith("12,5"));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void dateTimeHelpersProduceNonIsoLocalText() {
        Assertions.assertFalse(TextFormat.date(1700000000000L).isEmpty());
        Assertions.assertFalse(TextFormat.time(1700000000000L).isEmpty());
        String stamp = TextFormat.dateTime(1700000000000L);
        Assertions.assertFalse(stamp.isEmpty());
        Assertions.assertNotEquals("2023-11-14T22:13:20Z", stamp);
    }
}
