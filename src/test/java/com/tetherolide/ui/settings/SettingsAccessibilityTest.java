package com.tetherolide.ui.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the text role, error help and dialog ownership of the settings panels. */
public final class SettingsAccessibilityTest {

    @Test
    public void harnessStatusLabelsAreTextAndFieldsCarryHelp() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/settings/HarnessSettings.java");
        Assertions.assertTrue(
            source.contains("harnessError.setAccessibleRole(AccessibleRole.TEXT)"));
        Assertions.assertTrue(
            source.contains("saveStatus.setAccessibleRole(AccessibleRole.TEXT)"));
        Assertions.assertTrue(source.contains("field.setAccessibleHelp(problem)"));
        Assertions.assertTrue(source.contains("Ui.setStatus(harnessError, \"\")"));
    }

    @Test
    public void tokenizerAndUpdateStatusLabelsAreText() throws IOException {
        String tokenizer = read("src/main/java/com/tetherolide/ui/settings/TokenizerSettings.java");
        Assertions.assertTrue(
            tokenizer.contains("status.setAccessibleRole(AccessibleRole.TEXT)"));
        String updates = read("src/main/java/com/tetherolide/ui/settings/UpdateSettings.java");
        Assertions.assertTrue(
            updates.contains("urlStatus.setAccessibleRole(AccessibleRole.TEXT)"));
        Assertions.assertTrue(updates.contains("result.setAccessibleRole(AccessibleRole.TEXT)"));
        Assertions.assertTrue(updates.contains("urlField.setAccessibleHelp(problem)"));
    }

    @Test
    public void retentionStatusIsTextAndConfirmationHasAnOwner() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/settings/RetentionSettings.java");
        Assertions.assertTrue(source.contains("status.setAccessibleRole(AccessibleRole.TEXT)"));
        Assertions.assertTrue(source.contains("alert.initOwner(ownerWindow())"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
