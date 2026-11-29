package com.tetherolide.ui.markdown;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/** Guards the renderer against browser engines and external Markdown parsers. */
class NoWebViewSourceTest {

    private static final String[] FORBIDDEN = {
        "webview", "webengine", "javafx.scene.web", "org.jsoup",
        "org.commonmark", "com.vladsch.flexmark", "org.pegdown"
    };

    @Test
    void rendererSourcesHaveNoBrowserEngineOrMarkdownLibrary() throws Exception {
        File directory = new File("src/main/java/com/tetherolide/ui/markdown");
        File[] files = directory.listFiles();
        assertTrue(files != null && files.length > 0);
        for (int index = 0; index < files.length; index++) {
            File file = files[index];
            if (!file.getName().endsWith(".java")) {
                continue;
            }
            String source = new String(Files.readAllBytes(file.toPath()),
                StandardCharsets.UTF_8).toLowerCase();
            for (int term = 0; term < FORBIDDEN.length; term++) {
                assertFalse(source.contains(FORBIDDEN[term]),
                    file.getName() + " references " + FORBIDDEN[term]);
            }
        }
    }
}
