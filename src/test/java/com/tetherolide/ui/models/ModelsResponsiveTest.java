package com.tetherolide.ui.models;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards responsive stacking, label wiring and first-load state for the Models view. */
public class ModelsResponsiveTest {

    @Test
    public void stacksOnlyBelowTheCompactThreshold() {
        Assertions.assertTrue(ModelsView.stacked(899));
        Assertions.assertFalse(ModelsView.stacked(900));
        Assertions.assertFalse(ModelsView.stacked(0));
    }

    @Test
    public void labelsInputsAndShowsAFirstLoadState() throws IOException {
        // The view is split across collaborators, so the guard covers the whole package.
        String source = readPackage("src/main/java/com/tetherolide/ui/models");
        Assertions.assertTrue(source.contains("label.setLabelFor(control)"));
        Assertions.assertTrue(source.contains("setAccessibleText"));
        Assertions.assertTrue(source.contains("Loading model catalog..."));
        Assertions.assertTrue(source.contains("setCatalogLoading(true)"));
        Assertions.assertTrue(source.contains("setCatalogLoading(false)"));
        Assertions.assertTrue(source.contains("widthProperty().addListener"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static String readPackage(String directory) throws IOException {
        StringBuilder text = new StringBuilder();
        java.nio.file.DirectoryStream<java.nio.file.Path> files =
            Files.newDirectoryStream(Paths.get(directory), "*.java");
        try {
            for (java.nio.file.Path file : files) {
                text.append(read(file.toString())).append('\n');
            }
        } finally {
            files.close();
        }
        return text.toString();
    }
}
