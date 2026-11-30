package com.tetherolide.ui.components;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Source-level guards for the shared status helpers and their visual tones. */
public class UiStatusTest {

    @Test
    public void statusHelpersKeepOneLabelAndTwoTones() throws IOException {
        String source = new String(Files.readAllBytes(Paths.get(
            "src/main/java/com/tetherolide/ui/components/Ui.java")), StandardCharsets.UTF_8);
        Assertions.assertTrue(source.contains("public static Label status(String text)"));
        Assertions.assertTrue(source.contains("public static void setStatus(Label label, String text)"));
        Assertions.assertTrue(source.contains("label.getStyleClass().removeAll("
            + "\"status-success\", \"status-error\")"));
        Assertions.assertTrue(source.contains("public static void setStatusSuccess("));
        Assertions.assertTrue(source.contains("public static void setStatusError("));

        String css = new String(Files.readAllBytes(Paths.get(
            "src/main/resources/styles/app.css")), StandardCharsets.UTF_8);
        Assertions.assertTrue(css.contains(".status-success"));
        Assertions.assertTrue(css.contains(".status-error"));
    }
}
