package com.tetherolide.ui.usage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Locale;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the metric strip layout and the pure percent formatter for Usage. */
public class UsageResponsiveTest {

    @Test
    public void percentIsClampedAndFormattedToOneDecimal() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.US);
            Assertions.assertEquals("0.0%", UsageView.percent(0.0));
            Assertions.assertEquals("12.5%", UsageView.percent(0.125));
            Assertions.assertEquals("100.0%", UsageView.percent(1.0));
            Assertions.assertEquals("0.0%", UsageView.percent(-1.0));
            Assertions.assertEquals("100.0%", UsageView.percent(2.0));
            Assertions.assertEquals("0.0%", UsageView.percent(Double.NaN));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    public void metricTilesWrapAndCarryAccessibleText() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/usage/UsageView.java");
        Assertions.assertTrue(source.contains("setAccessibleText(name + \": \" + value)"));
        Assertions.assertTrue(source.contains("new FlowPane()"));
        Assertions.assertTrue(source.contains("countersFlow.setHgap"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
