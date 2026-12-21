package com.tetherolide.ui.theme;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Guards that the owned page views and the shared stylesheets agree: every style
 * class they use is styled, every empty-state icon exists, dialogs are owned by
 * their window, and the new shared rules stay readable in both themes. It reads
 * sources and CSS as text, so it runs without starting JavaFX.
 */
class ViewStylesTest {

    private static final Path APP = Paths.get("src/main/resources/styles/app.css");
    private static final Path LIGHT = Paths.get("src/main/resources/styles/light.css");

    @Test
    void everyStyleClassUsedByViewsHasAStylesheetRule() throws IOException {
        String css = read(APP);
        List<String> sources = viewSources();
        ArrayList<String> missing = new ArrayList<String>();
        for (int index = 0; index < sources.size(); index++) {
            String source = read(Paths.get(sources.get(index)));
            List<String> classes = styleClasses(source);
            for (int classIndex = 0; classIndex < classes.size(); classIndex++) {
                String name = classes.get(classIndex);
                if (!hasRule(css, name)) {
                    missing.add(sources.get(index) + " -> ." + name);
                }
            }
        }
        assertTrue(missing.isEmpty(), "Missing stylesheet rules: " + missing);
    }

    @Test
    void everyIconUsedByViewsExistsInTheIconCatalog() throws IOException {
        List<String> known = knownIcons();
        List<String> sources = viewSources();
        ArrayList<String> missing = new ArrayList<String>();
        for (int index = 0; index < sources.size(); index++) {
            String source = read(Paths.get(sources.get(index)));
            List<String> used = usedIcons(source);
            for (int iconIndex = 0; iconIndex < used.size(); iconIndex++) {
                String name = used.get(iconIndex);
                if (!known.contains(name)) {
                    missing.add(sources.get(index) + " -> " + name);
                }
            }
        }
        assertTrue(missing.isEmpty(), "Unknown icon names: " + missing);
    }

    @Test
    void dialogsAndChoosersBelongToTheirWindow() throws IOException {
        List<String> sources = viewSources();
        for (int index = 0; index < sources.size(); index++) {
            String path = sources.get(index);
            String source = read(Paths.get(path));
            assertFalse(source.contains("showSaveDialog(null)")
                || source.contains("showOpenDialog(null)")
                || source.contains("showOpenMultipleDialog(null)"),
                path + " opens a chooser without an owner window");
            int cursor = source.indexOf("showAndWait");
            while (cursor >= 0) {
                int windowStart = Math.max(0, cursor - 2400);
                String before = source.substring(windowStart, cursor);
                assertTrue(before.lastIndexOf("initOwner(") >= 0,
                    path + " shows a dialog without initOwner near offset " + cursor);
                cursor = source.indexOf("showAndWait", cursor + 1);
            }
        }
    }

    @Test
    void viewsDoNotHardcodeFontSizesThatIgnoreDisplayScaling() throws IOException {
        List<String> sources = viewSources();
        for (int index = 0; index < sources.size(); index++) {
            String path = sources.get(index);
            String source = read(Paths.get(path));
            assertFalse(source.contains("-fx-font-size"),
                path + " must not set a font size inline");
            assertFalse(source.contains(".setFont("),
                path + " must not set a font from code");
        }
    }

    @Test
    void sharedStylesKeepReadableContrastInBothThemes() throws IOException {
        String dark = read(APP);
        String light = dark + "\n" + read(LIGHT);

        assertRule(dark, ".diff-changed", "-fx-text-fill", "-t-accent-strong");
        assertRule(dark, ".diff-same", "-fx-text-fill", "-t-muted");
        assertRule(dark, ".md-text", "-fx-fill", "-t-text");
        assertRule(dark, ".palette-panel", "-fx-background-color", "-t-panel");
        assertRule(dark, ".palette-panel", "-fx-border-color", "-t-border");
        assertRule(dark, ".palette-overlay", "-fx-background-color", "-t-overlay");
        assertRule(dark, ".library-root", "-fx-background-color", "-t-bg");

        String[][] pairs = {
            { "-t-accent-strong", "-t-accent-soft" },
            { "-t-accent-strong", "-t-panel" },
            { "-t-muted", "-t-panel" },
            { "-t-text", "-t-panel" },
            { "-t-positive", "-t-panel" },
            { "-t-danger", "-t-panel" }
        };
        for (int theme = 0; theme < 2; theme++) {
            String stylesheet = theme == 0 ? dark : light;
            String name = theme == 0 ? "dark" : "light";
            for (int index = 0; index < pairs.length; index++) {
                String foreground = rootToken(stylesheet, pairs[index][0]);
                String background = rootToken(stylesheet, pairs[index][1]);
                assertTrue(contrastRatio(foreground, background) >= 4.5,
                    name + " theme: " + pairs[index][0] + " on " + pairs[index][1]
                        + " must stay readable");
            }
        }
    }

    @Test
    void stylesheetColorsStayNeutralOrWarm() throws IOException {
        Path[] sheets = { APP, LIGHT };
        for (int index = 0; index < sheets.length; index++) {
            Matcher colors = Pattern.compile("#([0-9a-fA-F]{6})(?:[0-9a-fA-F]{2})?")
                .matcher(read(sheets[index]));
            while (colors.find()) {
                String color = colors.group(1);
                int red = Integer.parseInt(color.substring(0, 2), 16);
                int green = Integer.parseInt(color.substring(2, 4), 16);
                int blue = Integer.parseInt(color.substring(4, 6), 16);
                assertTrue(red >= green && green >= blue,
                    "Color must remain neutral or warm: #" + color);
            }
        }
    }

    private static List<String> viewSources() {
        ArrayList<String> files = new ArrayList<String>();
        addJavaFiles(files, new File("src/main/java/com/tetherolide/ui/library"));
        addJavaFiles(files, new File("src/main/java/com/tetherolide/ui/models"));
        addJavaFiles(files, new File("src/main/java/com/tetherolide/ui/providers"));
        addJavaFiles(files, new File("src/main/java/com/tetherolide/ui/theme"));
        files.add("src/main/java/com/tetherolide/ui/agents/AgentsView.java");
        files.add("src/main/java/com/tetherolide/ui/data/DataView.java");
        files.add("src/main/java/com/tetherolide/ui/usage/UsageView.java");
        files.add("src/main/java/com/tetherolide/ui/integrations/IntegrationsView.java");
        files.add("src/main/java/com/tetherolide/ui/integrations/McpDialogs.java");
        files.add("src/main/java/com/tetherolide/ui/integrations/McpDetailRenderer.java");
        files.add("src/main/java/com/tetherolide/ui/integrations/TrustContent.java");
        files.add("src/main/java/com/tetherolide/ui/integrations/HarnessSection.java");
        files.add("src/main/java/com/tetherolide/ui/integrations/StackRow.java");
        files.add("src/main/java/com/tetherolide/ui/integrations/IntegrationsWidthListener.java");
        return files;
    }

    private static void addJavaFiles(List<String> target, File directory) {
        File[] children = directory.listFiles();
        if (children == null) {
            return;
        }
        for (int index = 0; index < children.length; index++) {
            File child = children[index];
            if (child.isDirectory()) {
                addJavaFiles(target, child);
            } else if (child.getName().endsWith(".java")) {
                target.add(child.getPath());
            }
        }
    }

    private static List<String> styleClasses(String source) {
        ArrayList<String> found = new ArrayList<String>();
        Matcher calls = Pattern.compile("getStyleClass\\(\\)\\.(?:add|addAll)\\(([^)]*)\\)")
            .matcher(source);
        while (calls.find()) {
            Matcher names = Pattern.compile("\"([^\"]+)\"").matcher(calls.group(1));
            while (names.find()) {
                found.add(names.group(1));
            }
        }
        Matcher inline = Pattern.compile("styleClass\\(\\s*\"([^\"]+)\"").matcher(source);
        while (inline.find()) {
            found.add(inline.group(1));
        }
        return found;
    }

    private static boolean hasRule(String css, String name) {
        return Pattern.compile("\\." + Pattern.quote(name) + "(?![\\w-])")
            .matcher(css).find();
    }

    private static List<String> knownIcons() throws IOException {
        ArrayList<String> names = new ArrayList<String>();
        String appIcons = read(Paths.get(
            "src/main/java/com/tetherolide/ui/components/AppIcons.java"));
        Matcher builtIn = Pattern.compile("\"([^\"]+)\"\\.equals\\(name\\)").matcher(appIcons);
        while (builtIn.find()) {
            names.add(builtIn.group(1));
        }
        String catalog = read(Paths.get(
            "src/main/java/com/tetherolide/ui/icons/SvgIconCatalog.java"));
        Matcher paths = Pattern.compile("\"icons/[^\"]*/([^\"/]+)\\.svg\"").matcher(catalog);
        while (paths.find()) {
            names.add(paths.group(1));
        }
        return names;
    }

    private static List<String> usedIcons(String source) {
        ArrayList<String> found = new ArrayList<String>();
        String[] patterns = {
            "new EmptyState\\(\\s*\"([^\"]+)\"",
            "AppIcons\\.create\\(\\s*\"([^\"]+)\"",
            "sidebarButton\\(\\s*\"[^\"]*\"\\s*,\\s*\"([^\"]+)\"",
            "actionButton\\(\\s*\"[^\"]*\"\\s*,\\s*\"([^\"]+)\""
        };
        for (int index = 0; index < patterns.length; index++) {
            Matcher matcher = Pattern.compile(patterns[index]).matcher(source);
            while (matcher.find()) {
                found.add(matcher.group(1));
            }
        }
        return found;
    }

    private static void assertRule(String css, String selector, String name, String expected) {
        assertTrue(declaration(rule(css, selector), name).equals(expected),
            selector + " must set " + name + ": " + expected);
    }

    private static String rule(String css, String selector) {
        String source = css.replaceAll("(?s)/\\*.*?\\*/", "");
        Matcher rules = Pattern.compile("(?s)([^{}]+)\\{([^{}]*)\\}").matcher(source);
        while (rules.find()) {
            String[] selectors = rules.group(1).split(",");
            for (int index = 0; index < selectors.length; index++) {
                if (selectors[index].trim().equals(selector)) {
                    return rules.group(2);
                }
            }
        }
        Assertions.fail("Missing CSS rule for " + selector);
        return "";
    }

    private static String declaration(String block, String name) {
        Matcher declaration = Pattern.compile("(?m)(?:^|;)\\s*" + Pattern.quote(name)
            + "\\s*:\\s*([^;]+);").matcher(block);
        assertTrue(declaration.find(), "Missing CSS declaration: " + name);
        return declaration.group(1).trim().toLowerCase();
    }

    private static String rootToken(String css, String name) {
        Matcher root = Pattern.compile("(?s)\\.root\\s*\\{([^}]*)\\}").matcher(css);
        String latest = null;
        while (root.find()) {
            latest = root.group(1);
        }
        assertTrue(latest != null, "Theme stylesheet must define a root block");
        return declaration(latest, name);
    }

    private static double contrastRatio(String foreground, String background) {
        double first = luminance(foreground);
        double second = luminance(background);
        double lighter = Math.max(first, second);
        double darker = Math.min(first, second);
        return (lighter + 0.05) / (darker + 0.05);
    }

    private static double luminance(String color) {
        String hex = color.substring(1);
        double red = channel(hex.substring(0, 2));
        double green = channel(hex.substring(2, 4));
        double blue = channel(hex.substring(4, 6));
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
    }

    private static double channel(String value) {
        double normalized = Integer.parseInt(value, 16) / 255.0;
        return normalized <= 0.04045 ? normalized / 12.92
            : Math.pow((normalized + 0.055) / 1.055, 2.4);
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
}
