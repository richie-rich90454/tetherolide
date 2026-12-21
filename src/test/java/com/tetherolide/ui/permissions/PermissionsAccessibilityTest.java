package com.tetherolide.ui.permissions;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the announced form errors, status roles and dialog ownership of Permissions. */
public final class PermissionsAccessibilityTest {

    @Test
    public void statusLabelsAreText() throws IOException {
        String source = read(
            "src/main/java/com/tetherolide/ui/permissions/PermissionsSection.java");
        Assertions.assertTrue(
            source.contains("this.ruleStatus.setAccessibleRole(AccessibleRole.TEXT)"));
        Assertions.assertTrue(
            source.contains("this.formStatus.setAccessibleRole(AccessibleRole.TEXT)"));
        Assertions.assertTrue(source.contains("this.effectBox.setAccessibleText(\"Effect\")"));
    }

    @Test
    public void formErrorsAreAnnouncedAndPointAtTheField() throws IOException {
        String source = read(
            "src/main/java/com/tetherolide/ui/permissions/PermissionsSection.java");
        Assertions.assertTrue(source.contains("showFormError(priorityProblem, priorityField)"));
        Assertions.assertTrue(source.contains("field.setAccessibleHelp(message)"));
        Assertions.assertTrue(
            source.contains("notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT)"));
    }

    @Test
    public void confirmationDialogsHaveAnOwner() throws IOException {
        String source = read(
            "src/main/java/com/tetherolide/ui/permissions/PermissionsSection.java");
        Assertions.assertTrue(source.contains("alert.initOwner(ownerWindow())"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
