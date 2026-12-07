package com.tetherolide.ui.accessibility;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/**
 * Static accessibility guard for the page views: every raw control needs a name,
 * every field-caption helper must associate its label, and both themes must keep
 * a focus style. It reads the sources as text so it runs without JavaFX.
 */
class ViewAccessibilitySourceTest {

    private static final String[] VIEW_SOURCES = {
        "src/main/java/com/tetherolide/ui/agents/AgentsView.java",
        "src/main/java/com/tetherolide/ui/data/DataView.java",
        "src/main/java/com/tetherolide/ui/library/LibraryView.java",
        "src/main/java/com/tetherolide/ui/providers/ProvidersView.java",
        "src/main/java/com/tetherolide/ui/integrations/IntegrationsView.java",
        "src/main/java/com/tetherolide/ui/models/ModelsView.java",
        "src/main/java/com/tetherolide/ui/usage/UsageView.java",
        "src/main/java/com/tetherolide/ui/edit/EditView.java"
    };

    private static final String[] CONTROL_TYPES = {
        "Button", "TextField", "ComboBox", "ListView", "TableView"
    };

    @Test
    void everyControlHasTextOrAccessibleText() throws Exception {
        for (int index = 0; index < VIEW_SOURCES.length; index++) {
            String path = VIEW_SOURCES[index];
            String source = read(path);
            String[] lines = source.split("\\r?\\n");
            for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
                String line = lines[lineIndex];
                for (int typeIndex = 0; typeIndex < CONTROL_TYPES.length; typeIndex++) {
                    checkControls(path, source, line, lineIndex + 1, CONTROL_TYPES[typeIndex]);
                }
            }
        }
    }

    private void checkControls(String path, String source, String line, int lineNumber,
                               String type) {
        String marker = "new " + type;
        int index = line.indexOf(marker);
        while (index >= 0) {
            int after = index + marker.length();
            boolean isControl = after < line.length();
            char next = isControl ? line.charAt(after) : ' ';
            if (!isControl || (next != '(' && next != '<' && next != ' ')) {
                index = line.indexOf(marker, after);
                continue;
            }
            String arguments = arguments(line, after);
            boolean named = "Button".equals(type) && arguments.trim().length() > 0;
            if (!named) {
                String variable = variableName(line, index);
                boolean accessible = variable != null
                    && (source.contains(variable + ".setAccessibleText(")
                        || source.contains("FocusSupport.install(" + variable + ",")
                        || source.contains("FocusSupport.install(" + variable + ", "));
                assertTrue(accessible, path + ":" + lineNumber + " " + type
                    + " has no text or accessible text");
            }
            index = line.indexOf(marker, after);
        }
    }

    /** Text between the first '(' at or after start and its matching ')'. */
    private String arguments(String line, int start) {
        int open = line.indexOf('(', start);
        if (open < 0) {
            return "";
        }
        int depth = 0;
        StringBuilder text = new StringBuilder();
        for (int index = open; index < line.length(); index++) {
            char current = line.charAt(index);
            if (current == '(') {
                depth++;
                if (depth == 1) {
                    continue;
                }
            } else if (current == ')') {
                depth--;
                if (depth == 0) {
                    break;
                }
            }
            if (depth >= 1) {
                text.append(current);
            }
        }
        return text.toString();
    }

    /** Name of the variable directly assigned from the construction, or null. */
    private String variableName(String line, int markerIndex) {
        int equals = line.lastIndexOf('=', markerIndex);
        if (equals < 0) {
            return null;
        }
        String between = line.substring(equals + 1, markerIndex);
        if (between.indexOf('(') >= 0 || between.indexOf(',') >= 0) {
            return null;
        }
        int end = equals - 1;
        while (end >= 0 && Character.isWhitespace(line.charAt(end))) {
            end--;
        }
        int start = end;
        while (start >= 0 && Character.isJavaIdentifierPart(line.charAt(start))) {
            start--;
        }
        if (start == end) {
            return null;
        }
        return line.substring(start + 1, end + 1);
    }

    @Test
    void fieldCaptionHelpersAssociateTheirControl() throws Exception {
        for (int index = 0; index < VIEW_SOURCES.length; index++) {
            String path = VIEW_SOURCES[index];
            String source = read(path);
            int method = source.indexOf("Label fieldLabel(");
            if (method < 0) {
                continue;
            }
            int end = source.indexOf("return label;", method);
            if (end < 0) {
                end = Math.min(source.length(), method + 800);
            }
            String body = source.substring(method, end);
            assertTrue(body.contains("new Label("), path + " fieldLabel must build a Label");
            assertTrue(body.contains("setLabelFor("),
                path + " field caption must call setLabelFor");
        }
    }

    @Test
    void focusStylesCoverControlsAndBothThemes() throws Exception {
        String app = read("src/main/resources/styles/app.css");
        String[] selectors = {
            ".button:focused", ".toggle-button:focused", ".menu-button:focused",
            ".text-field:focused", ".text-area:focused", ".combo-box:focused",
            ".list-view:focused", ".table-view:focused", ".table-row-cell:focused",
            ".list-cell:focused", ".radio-button:focused", ".check-box:focused"
        };
        for (int index = 0; index < selectors.length; index++) {
            assertTrue(app.contains(selectors[index]),
                "app.css is missing a focus style for " + selectors[index]);
        }
        assertTrue(app.contains("-t-focus"),
            "focus styles must use the shared focus token, not a literal color");
        String light = read("src/main/resources/styles/light.css");
        assertTrue(light.contains("-t-focus"), "light theme must define the focus token");
        assertFalse(light.contains(":focused"),
            "light theme should override tokens, not duplicate focus rules");
    }

    private static String read(String path) throws Exception {
        File file = new File(path);
        assertTrue(file.isFile(), "Missing source file: " + path);
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
