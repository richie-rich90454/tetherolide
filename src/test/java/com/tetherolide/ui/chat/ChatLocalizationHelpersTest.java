package com.tetherolide.ui.chat;

import com.tetherolide.ui.components.TextFormat;
import java.util.Locale;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the locale-aware display formatting inside the chat package. */
public class ChatLocalizationHelpersTest {

    @Test
    public void relativeTimeFallsBackToTheSharedDateFormatter() {
        long then = 1600000000000L;
        long now = then + 30L * 86400000L;
        Assertions.assertEquals(TextFormat.date(then), ChatView.relativeTime(now, then));
    }

    @Test
    public void byteSizesUseTheLocaleDecimalSeparator() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            Assertions.assertEquals("1,0 MB", ChatView.formatBytes(1024L * 1024L));
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    public void latencyUsesTheLocaleDecimalSeparator() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            Assertions.assertEquals("1,5 s", MessageMetadata.latency(1500L));
        } finally {
            Locale.setDefault(original);
        }
    }
}
