package com.tetherolide.ui.usage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Source-level guards for the cache report shown by the Usage view. */
public class UsageCacheReportTest {

    @Test
    public void usageShowsCacheSplitSavingsAndInvalidationReasons() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/usage/UsageView.java");

        Assertions.assertTrue(source.contains("Cache read tokens"));
        Assertions.assertTrue(source.contains("Cache creation tokens"));
        Assertions.assertTrue(source.contains("Measured hit rate"));
        Assertions.assertTrue(source.contains("Estimated savings (tokens)"));
        Assertions.assertTrue(source.contains("getLastInvalidationReasons()"));
        Assertions.assertTrue(source.contains("Last prefix invalidation reasons"));
        Assertions.assertTrue(source.contains("No prefix invalidation reasons reported"));
    }

    @Test
    public void usageWordingIsHonestAboutEstimatesAndRetention() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/usage/UsageView.java");

        Assertions.assertTrue(source.contains("token estimates, not"));
        Assertions.assertTrue(source.contains("retention"));
        Assertions.assertTrue(source.contains("not savings"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
