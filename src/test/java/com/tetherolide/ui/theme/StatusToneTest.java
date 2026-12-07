package com.tetherolide.ui.theme;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards the success and danger tones and the empty-state selector. */
class StatusToneTest {

    private static final Path APP = Paths.get("src/main/resources/styles/app.css");
    private static final Path LIGHT = Paths.get("src/main/resources/styles/light.css");

    @Test
    void successAndDangerStayDistinctAndWarm() throws IOException {
        assertTone(APP);
        assertTone(LIGHT);
    }

    @Test
    void emptyIconRuleTargetsTheMarkerClassAndTheOrphanRuleIsGone() throws IOException {
        String css = read(APP);
        assertTrue(css.contains(".empty-icon .icon-stroke"));
        assertTrue(css.contains(".empty-icon .icon-fill"));
        assertFalse(css.contains(".empty-icon .icon .icon-stroke"));
        assertFalse(css.contains(".table-placeholder"));
    }

    private static void assertTone(Path path) throws IOException {
        String css = read(path);
        String positive = token(css, "-t-positive");
        String danger = token(css, "-t-danger");
        assertNotEquals(positive, danger, "Success and danger must not share a color");
        assertWarm(positive);
        assertWarm(danger);
    }

    private static void assertWarm(String color) {
        int red = Integer.parseInt(color.substring(1, 3), 16);
        int green = Integer.parseInt(color.substring(3, 5), 16);
        int blue = Integer.parseInt(color.substring(5, 7), 16);
        assertTrue(red >= green && green >= blue,
            "Tone must stay neutral or warm: " + color);
    }

    private static String token(String css, String name) {
        int start = css.indexOf(name + ":");
        int end = css.indexOf(';', start);
        return css.substring(start + name.length() + 1, end).trim();
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
}
