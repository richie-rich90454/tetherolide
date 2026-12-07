package com.tetherolide.ui.icons;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.tetherolide.ui.components.AppIcons;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Path;
import javafx.scene.shape.Rectangle;
import org.junit.jupiter.api.Test;

/** Guards the bounded SVG pipeline, cache behaviour and theme-aware styling. */
public class SvgIconPipelineTest {

    @Test
    public void parsesInlineSvgIntoThemedShapes() {
        String svg = "<svg viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"currentColor\""
            + " stroke-width=\"2\">"
            + "<path d=\"M4 5h16v11H9l-5 4V5z\"/>"
            + "<circle cx=\"12\" cy=\"12\" r=\"3\" fill=\"currentColor\" stroke=\"none\"/>"
            + "</svg>";
        Group group = SvgIconParser.parse(svg);
        assertEquals(2, group.getChildren().size());
        assertTrue(group.getStyleClass().contains("icon"));
        Path path = (Path) group.getChildren().get(0);
        assertTrue(path.getStyleClass().contains("icon-stroke"));
        assertFalse(path.getStyleClass().contains("icon-fill"));
        Circle circle = (Circle) group.getChildren().get(1);
        assertTrue(circle.getStyleClass().contains("icon-fill"));
        assertFalse(circle.getStyleClass().contains("icon-stroke"));
        assertNull(circle.getStroke());
    }

    @Test
    public void ignoresUnsupportedElementsAndAttributes() {
        String svg = "<svg viewBox=\"0 0 24 24\">"
            + "<defs><linearGradient id=\"g\"><stop offset=\"0\"/></linearGradient></defs>"
            + "<ellipse cx=\"12\" cy=\"12\" rx=\"9\" ry=\"5\"/>"
            + "<text x=\"1\" y=\"1\">hello</text>"
            + "<rect x=\"1\" y=\"2\" width=\"3\" height=\"4\"/>"
            + "</svg>";
        Group group = SvgIconParser.parse(svg);
        assertEquals(1, group.getChildren().size());
        assertTrue(group.getChildren().get(0) instanceof Rectangle);
    }

    @Test
    public void rejectsOversizedDocuments() {
        StringBuilder svg = new StringBuilder("<svg>");
        while (svg.length() <= SvgIconParser.MAX_DOCUMENT_LENGTH) {
            svg.append("<!-- pad -->");
        }
        svg.append("</svg>");
        try {
            SvgIconParser.parse(svg.toString());
            fail("Expected the size cap to reject the document");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("exceeds"));
        }
    }

    @Test
    public void rejectsTooManyElements() {
        StringBuilder svg = new StringBuilder("<svg>");
        for (int i = 0; i < SvgIconParser.MAX_ELEMENTS; i++) {
            svg.append("<rect width=\"1\" height=\"1\"/>");
        }
        svg.append("</svg>");
        try {
            SvgIconParser.parse(svg.toString());
            fail("Expected the element cap to reject the document");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("elements"));
        }
    }

    @Test
    public void rejectsOverlongPathData() {
        StringBuilder data = new StringBuilder();
        while (data.length() <= SvgPathParser.MAX_PATH_DATA) {
            data.append("M0 0 ");
        }
        try {
            SvgPathParser.parse(data.toString());
            fail("Expected the path length cap to reject the data");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("characters"));
        }
    }

    @Test
    public void cacheHitReturnsDistinctNodes() {
        SvgIconLoader.clearCache();
        Group first = SvgIconLoader.create("action-01");
        Group second = SvgIconLoader.create("action-01");
        assertNotNull(first);
        assertNotNull(second);
        assertNotSame(first, second);
        assertEquals(1, SvgIconLoader.cachedEntryCount());
        assertEquals(first.getChildren().size(), second.getChildren().size());
        assertTrue(first.getChildren().get(0) instanceof Line);
    }

    @Test
    public void themeVariantIsPartOfTheCacheKey() {
        SvgIconLoader.clearCache();
        Group dark = SvgIconLoader.create("action-01", "dark");
        Group light = SvgIconLoader.create("action-01", "light");
        assertNotNull(dark);
        assertNotNull(light);
        assertNotSame(dark, light);
        assertEquals(2, SvgIconLoader.cachedEntryCount());
        Node darkLine = dark.getChildren().get(0);
        Node lightLine = light.getChildren().get(0);
        assertTrue(darkLine.getStyleClass().contains("icon-stroke"));
        assertEquals(darkLine.getStyleClass(), lightLine.getStyleClass());
    }

    @Test
    public void appIconsKeepsHandDrawnNamesAndFallsBackToSvg() {
        Group chat = (Group) AppIcons.create("chat");
        assertTrue(chat.getChildren().get(0) instanceof Rectangle,
            "Hand-drawn chat icon should win over the bundled SVG");
        Group action = (Group) AppIcons.create("action-01");
        assertNotNull(action);
        assertTrue(action.getChildren().get(0) instanceof Line);
        Group unknown = (Group) AppIcons.create("does-not-exist");
        assertEquals(1, unknown.getChildren().size());
    }

    @Test
    public void everyCatalogedSvgParses() throws IOException {
        List<String> paths = SvgIconCatalog.allPaths();
        assertFalse(paths.isEmpty());
        for (int i = 0; i < paths.size(); i++) {
            String path = paths.get(i);
            InputStream stream = SvgIconPipelineTest.class.getResourceAsStream("/" + path);
            assertNotNull(stream, "Missing resource: " + path);
            String source = readAll(stream);
            Group group = SvgIconParser.parse(source);
            assertNotNull(group, "Failed to parse: " + path);
        }
    }

    private static String readAll(InputStream stream) throws IOException {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read = stream.read(buffer);
            while (read >= 0) {
                output.write(buffer, 0, read);
                read = stream.read(buffer);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            stream.close();
        }
    }
}
