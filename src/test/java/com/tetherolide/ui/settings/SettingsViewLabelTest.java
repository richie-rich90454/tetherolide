package com.tetherolide.ui.settings;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards that every Settings field caption is tied to its control. */
public class SettingsViewLabelTest {

    @Test
    public void fieldLabelHelperAssociatesItsControl() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/settings/SettingsView.java");
        assertTrue(source.contains("static Label fieldLabel(String text, Node control)"));
        assertTrue(source.contains("label.setLabelFor(control);"));
    }

    @Test
    public void everyCaptionUsesTheHelper() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/settings/SettingsView.java");
        assertTrue(source.contains("fieldLabel(\"Codex executable\", codexField)"));
        assertTrue(source.contains("fieldLabel(\"OpenCode URL\", openCodeField)"));
        assertTrue(source.contains("fieldLabel(\"Claude Code executable\", claudeField)"));
        assertTrue(source.contains("fieldLabel(\"ACP executable\", acpField)"));
        assertTrue(source.contains("fieldLabel(\"Manifest URL\", updateUrlField)"));
        assertTrue(source.contains("fieldLabel(\"Delete data older than\", retentionAge)"));
        assertTrue(source.contains("fieldLabel(\"Local tokenizer.json path\", tokenizerPathField)"));
        assertTrue(source.contains("fieldLabel(\"Model family key\", tokenizerFamilyField)"));
        assertFalse(source.contains("new Label(\"Codex executable\")"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
