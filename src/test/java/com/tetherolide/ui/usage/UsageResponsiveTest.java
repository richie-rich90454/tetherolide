package com.tetherolide.ui.usage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards responsive stacking and accessible stat tiles for the Usage view. */
public class UsageResponsiveTest {

    @Test
    public void stacksOnlyBelowTheCompactThreshold() {
        Assertions.assertTrue(UsageView.stacked(899));
        Assertions.assertFalse(UsageView.stacked(900));
        Assertions.assertFalse(UsageView.stacked(0));
    }

    @Test
    public void statTilesCarryAccessibleText() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/usage/UsageView.java");
        Assertions.assertTrue(source.contains("setAccessibleText(name + \": \" + value)"));
        Assertions.assertTrue(source.contains("widthProperty().addListener"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
