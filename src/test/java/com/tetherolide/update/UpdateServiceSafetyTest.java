package com.tetherolide.update;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Source-level guard for the update check's network bounds. */
public class UpdateServiceSafetyTest {

    @Test
    public void checkNeverFollowsRedirectsOrSendsCredentials() throws IOException {
        String source = read("src/main/java/com/tetherolide/update/UpdateService.java");
        assertTrue(source.contains("setInstanceFollowRedirects(false)"));
        assertFalse(source.contains("Authorization"));
        assertFalse(source.contains("setRequestProperty(\"Cookie\""));
        assertFalse(source.contains(".download("));
        assertFalse(source.contains("install("));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
