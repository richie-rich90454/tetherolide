package com.tetherolide.ui.theme;

import java.io.IOException;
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

/** Guards the application-wide typography, geometry and theme contrast contract. */
public class ThemeStylesTest {

    private static final Path BASE_CSS = Paths.get("src/main/resources/styles/app.css");
    private static final Path LIGHT_CSS = Paths.get("src/main/resources/styles/light.css");

    @Test
    public void bundledNotoSansAndTenPixelRadiusRemainGlobal() throws IOException {
        String base = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        Matcher fonts = Pattern.compile("(?m)^\\s*-fx-font-family\\s*:\\s*([^;]+);")
            .matcher(base);
        int fontDeclarations = 0;
        while (fonts.find()) {
            fontDeclarations++;
            Assertions.assertEquals("\"Noto Sans\"", fonts.group(1).trim());
        }
        Assertions.assertTrue(fontDeclarations > 0);
        String sharedTextRules = rule(base, "*");
        Assertions.assertEquals("gray", declaration(sharedTextRules,
            "-fx-font-smoothing-type"),
            "All text must use grayscale smoothing to avoid colored subpixel fringes");
        Assertions.assertTrue(Files.isRegularFile(Paths.get(
            "src/main/resources/fonts/NotoSans-Variable.ttf")));

        Matcher radii = Pattern.compile(
            "(?m)^\\s*-fx-(?:background|border)-radius\\s*:\\s*([^;]+);")
            .matcher(base);
        List<String> values = new ArrayList<String>();
        while (radii.find()) {
            values.add(radii.group(1).trim());
        }
        Assertions.assertEquals(2, values.size(), "Only the shared geometry token may set radii");
        for (String value : values) {
            Assertions.assertEquals("10", value);
        }
        Assertions.assertFalse(Pattern.compile(
            "(?m)^\\s*-fx-(?:background|border)-radius\\s*:").matcher(light).find(),
            "The light theme must not override shared geometry");
        Assertions.assertEquals("24", declaration(rule(base, ".library-tag"),
            "-fx-min-height"), "Tags must keep the shared radius without becoming capsules");
    }

    @Test
    public void themesKeepPureBackgroundsAndReadableSelectedNavigationIcons() throws IOException {
        String dark = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        Assertions.assertEquals("#000000", rootToken(dark, "-fx-background"));
        Assertions.assertEquals("#000000", rootToken(dark, "-t-bg"));
        Assertions.assertEquals("#ffffff", rootToken(light, "-fx-background"));
        Assertions.assertEquals("#ffffff", rootToken(light, "-t-bg"));

        String darkForeground = rootToken(dark, "-t-strong-foreground");
        String darkSurface = rootToken(dark, "-t-accent");
        String lightForeground = rootToken(light, "-t-strong-foreground");
        String lightSurface = declaration(rule(light, ".nav-button:selected"),
            "-fx-background-color");
        Assertions.assertTrue(contrastRatio(darkForeground, darkSurface) >= 4.5,
            "Dark selected navigation must meet readable contrast");
        Assertions.assertTrue(contrastRatio(lightForeground, lightSurface) >= 4.5,
            "Light selected navigation must meet readable contrast");

        String lightStroke = rule(light, ".nav-button:selected .icon .icon-stroke");
        String lightFill = rule(light, ".nav-button:selected .icon .icon-fill");
        Assertions.assertEquals("-t-strong-foreground", declaration(lightStroke, "-fx-stroke"));
        Assertions.assertEquals("-t-strong-foreground", declaration(lightFill, "-fx-fill"));

        String darkStroke = rule(dark, ".nav-button:selected .icon .icon-stroke");
        String darkFill = rule(dark, ".nav-button:selected .icon .icon-fill");
        Assertions.assertEquals("-t-strong-foreground", declaration(darkStroke, "-fx-stroke"));
        Assertions.assertEquals("-t-strong-foreground", declaration(darkFill, "-fx-fill"));
    }

    @Test
    public void selectedMoreWorkspaceKeepsItsLabelAndArrowReadable() throws IOException {
        String dark = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        String selectedLabel = rule(dark, ".nav-more.nav-selected .label");
        String selectedArrow = rule(dark, ".nav-more.nav-selected .arrow");
        Assertions.assertEquals("-t-strong-foreground",
            declaration(selectedLabel, "-fx-text-fill"));
        Assertions.assertEquals("-t-strong-foreground",
            declaration(selectedArrow, "-fx-background-color"));

        String darkBackground = declaration(rule(dark, ".nav-more.nav-selected"),
            "-fx-background-color");
        String lightBackground = declaration(rule(light, ".nav-more.nav-selected"),
            "-fx-background-color");
        Assertions.assertTrue(contrastRatio(rootToken(dark, "-t-strong-foreground"),
            rootToken(dark, "-t-accent")) >= 4.5);
        Assertions.assertTrue(contrastRatio(rootToken(light, "-t-strong-foreground"),
            lightBackground) >= 4.5);
        Assertions.assertEquals("#1a1a1a", lightBackground);
    }

    @Test
    public void emptyTableRowsDoNotLookLikeMissingDataBands() throws IOException {
        String dark = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        String emptyRow = rule(dark, ".table-row-cell:empty");
        Assertions.assertEquals("-t-panel",
            declaration(emptyRow, "-fx-background-color"));
        Assertions.assertEquals("transparent",
            declaration(emptyRow, "-fx-border-color"));

        String emptyCell = rule(dark, ".table-row-cell:empty .table-cell");
        Assertions.assertEquals("transparent",
            declaration(emptyCell, "-fx-border-color"));

        String lightEmptyRow = rule(light, ".table-row-cell:empty");
        Assertions.assertEquals("-t-panel",
            declaration(lightEmptyRow, "-fx-background-color"));
        Assertions.assertEquals("transparent",
            declaration(lightEmptyRow, "-fx-border-color"));
    }

    @Test
    public void libraryStatisticsUseStraightThemeAwareSeparators() throws IOException {
        String dark = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        Assertions.assertEquals("-t-border", declaration(
            rule(dark, ".library-stat-separator"), "-fx-stroke"));
        Assertions.assertFalse(dark.contains(".library-stat.separated"),
            "Statistics separators must not be drawn by rounded container borders");
        Assertions.assertFalse(light.contains(".library-stat.separated"),
            "The light theme must use the same straight separator geometry");
    }

    @Test
    public void popupLabelsUseThemeForegroundTokens() throws IOException {
        String dark = read(BASE_CSS);
        Assertions.assertEquals("-t-text",
            declaration(rule(dark, ".menu-item .label"), "-fx-text-fill"));
        Assertions.assertEquals("-t-text",
            declaration(rule(dark, ".menu-item:focused .label"), "-fx-text-fill"));
        Assertions.assertEquals("-t-text",
            declaration(rule(dark, ".tooltip .label"), "-fx-text-fill"));
    }

    @Test
    public void accentActionIconsUseReadableForegroundInBothThemes() throws IOException {
        String dark = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        assertAccentActionIcon(dark);

        String darkForeground = rootToken(dark, "-t-strong-foreground");
        String darkAccent = rootToken(dark, "-t-accent");
        String lightForeground = rootToken(light, "-t-strong-foreground");
        String lightAccent = rootToken(light, "-t-accent");
        Assertions.assertTrue(contrastRatio(darkForeground, darkAccent) >= 4.5,
            "Dark primary action icons must remain distinguishable from the gold button");
        Assertions.assertTrue(contrastRatio(lightForeground, lightAccent) >= 4.5,
            "Light primary action icons must remain distinguishable from the dark button");
    }

    @Test
    public void selectedLibraryIconsKeepOutlineAndFillGeometryDistinct() throws IOException {
        String dark = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        String[] selectedLibrarySelectors = {
            ".library-home.active", ".library-nav-item.library-home.active"
        };
        for (String selector : selectedLibrarySelectors) {
            assertLibraryIconRules(light, selector);
        }

        Assertions.assertEquals("-t-text", declaration(
            rule(dark, ".library-home.active .icon .icon-stroke"), "-fx-stroke"));
        Assertions.assertEquals("-t-text", declaration(
            rule(dark, ".library-home.active .icon .icon-fill"), "-fx-fill"));
        Assertions.assertEquals("-t-elevated", declaration(
            rule(dark, ".library-home.active"), "-fx-background-color"));
        Assertions.assertTrue(contrastRatio(rootToken(dark, "-t-text"),
            rootToken(dark, "-t-elevated")) >= 4.5,
            "Dark Library sidebar selection must remain readable and distinct from the top tab");
    }

    @Test
    public void screenshotThemeChangesKeepTheSettingsControlInSync() throws IOException {
        String capture = read(Paths.get("scripts/screenshots/Capture.java"));
        String manager = read(Paths.get("src/main/java/com/tetherolide/ui/theme/ThemeManager.java"));
        Assertions.assertTrue(capture.contains(
            "ThemeManager.setTheme(scene, state, shot.light ? \"light\" : \"dark\")"),
            "Theme captures must use the application theme path so Settings reflects each image");
        Assertions.assertFalse(Pattern.compile("state\\.setTheme\\(shot\\.light")
            .matcher(capture).find(),
            "Direct theme mutation bypasses bound controls and can produce misleading captures");
        Assertions.assertTrue(capture.contains("assertSettingsThemeMatchesCapture()"),
            "Settings captures must verify the visible theme control before saving the image");
        Assertions.assertTrue(capture.contains("areThemeControlsSynchronized(session.state)"),
            "Captures must verify the actual bound Settings control before saving the image");
        Assertions.assertTrue(manager.contains("new WeakHashMap<AppState"),
            "Theme controls must remain scoped to the owning application state");
        Assertions.assertTrue(manager.contains("WeakReference<CheckBox>"),
            "Theme control tracking must not retain obsolete screens");
    }

    @Test
    public void libraryCategoryAndFavoriteStatesDoNotFillOutlineIcons() throws IOException {
        String dark = read(BASE_CSS);
        String activeOutline = rule(dark, ".library-nav-item.active .icon .icon-stroke");
        Assertions.assertEquals("-t-accent", declaration(activeOutline, "-fx-stroke"));
        Assertions.assertFalse(hasDeclaration(activeOutline, "-fx-fill"),
            "Selecting a Library category must not fill its outline icon");

        String activeFill = rule(dark, ".library-nav-item.active .icon .icon-fill");
        Assertions.assertEquals("-t-accent", declaration(activeFill, "-fx-fill"));

        String favoriteHover = rule(dark, ".library-favorite-button:hover .icon .icon-stroke");
        Assertions.assertEquals("-t-accent", declaration(favoriteHover, "-fx-stroke"));
        Assertions.assertFalse(hasDeclaration(favoriteHover, "-fx-fill"),
            "Hovering a favorite action must not make its outline star look saved");

        String favoriteFill = rule(dark, ".library-favorite-button .icon .icon-fill");
        Assertions.assertEquals("-t-accent", declaration(favoriteFill, "-fx-fill"));
    }

    @Test
    public void commonTextFocusAndDisabledStatesRemainReadable() throws IOException {
        String dark = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        assertReadableThemeStates(dark);
        assertReadableThemeStates(light);

        String disabled = rule(dark, ".button:disabled");
        Assertions.assertEquals("1", declaration(disabled, "-fx-opacity"),
            "Disabled actions must not be dimmed a second time through opacity");
        Assertions.assertEquals("-t-surface",
            declaration(disabled, "-fx-background-color"));
        Assertions.assertEquals("-t-disabled", declaration(disabled, "-fx-text-fill"));

        String disabledStroke = rule(dark, ".button:disabled .icon .icon-stroke");
        Assertions.assertEquals("-t-disabled", declaration(disabledStroke, "-fx-stroke"));
        String disabledFill = rule(dark, ".button:disabled .icon .icon-fill");
        Assertions.assertEquals("-t-disabled", declaration(disabledFill, "-fx-fill"));

        String disabledCheckbox = rule(dark, ".check-box:disabled");
        Assertions.assertEquals("1", declaration(disabledCheckbox, "-fx-opacity"));
        Assertions.assertEquals("-t-disabled",
            declaration(disabledCheckbox, "-fx-text-fill"));
        String disabledCheckboxBox = rule(dark, ".check-box:disabled .box");
        Assertions.assertEquals("-t-surface",
            declaration(disabledCheckboxBox, "-fx-background-color"));
        Assertions.assertEquals("-t-muted",
            declaration(disabledCheckboxBox, "-fx-border-color"));

        String disabledToolToggle = rule(dark, ".workspace-tool-toggle:disabled");
        Assertions.assertEquals("1", declaration(disabledToolToggle, "-fx-opacity"));
        Assertions.assertEquals("-t-disabled",
            declaration(disabledToolToggle, "-fx-text-fill"));
        String disabledToolBox = rule(dark, ".workspace-tool-toggle:disabled .box");
        Assertions.assertEquals("-t-muted", declaration(disabledToolBox, "-fx-border-color"));

        String disabledMenuItem = rule(dark, ".menu-item:disabled");
        Assertions.assertEquals("1", declaration(disabledMenuItem, "-fx-opacity"));
        String disabledMenuLabel = rule(dark, ".menu-item:disabled .label");
        Assertions.assertEquals("-t-disabled",
            declaration(disabledMenuLabel, "-fx-text-fill"));
    }

    private static void assertReadableThemeStates(String stylesheet) {
        String text = rootToken(stylesheet, "-t-text");
        String muted = rootToken(stylesheet, "-t-muted");
        String disabled = rootToken(stylesheet, "-t-disabled");
        String focus = rootToken(stylesheet, "-t-focus");
        String surface = rootToken(stylesheet, "-t-surface");
        String elevated = rootToken(stylesheet, "-t-elevated");
        Assertions.assertTrue(contrastRatio(text, surface) >= 4.5,
            "Primary text must remain readable on secondary surfaces");
        Assertions.assertTrue(contrastRatio(muted, elevated) >= 4.5,
            "Secondary text must remain readable on control surfaces");
        Assertions.assertTrue(contrastRatio(disabled, surface) >= 4.5,
            "Disabled control labels must remain legible");
        Assertions.assertTrue(contrastRatio(focus, elevated) >= 3.0,
            "Focus outlines must remain visible against controls");
    }

    private static void assertAccentActionIcon(String stylesheet) {
        String stroke = rule(stylesheet, ".primary-button .icon .icon-stroke");
        String fill = rule(stylesheet, ".primary-button .icon .icon-fill");
        Assertions.assertEquals("-t-strong-foreground", declaration(stroke, "-fx-stroke"),
            "Primary action line icons must use the same high-contrast color as their label");
        Assertions.assertEquals("-t-strong-foreground", declaration(fill, "-fx-fill"),
            "Primary action filled icons must use the same high-contrast color as their label");
    }

    private static void assertLibraryIconRules(String stylesheet, String selector) {
        String outline = rule(stylesheet, selector + " .icon .icon-stroke");
        Assertions.assertEquals("-t-strong-foreground", declaration(outline, "-fx-stroke"));
        Assertions.assertFalse(hasDeclaration(outline, "-fx-fill"),
            "Selected Library outline icons must stay hollow: " + selector);

        String filled = rule(stylesheet, selector + " .icon .icon-fill");
        Assertions.assertEquals("-t-strong-foreground", declaration(filled, "-fx-fill"));
    }

    private static boolean hasDeclaration(String block, String name) {
        return Pattern.compile("(?m)(?:^|;)\\s*" + Pattern.quote(name) + "\\s*:")
            .matcher(block).find();
    }

    @Test
    public void themePaletteUsesOnlyNeutralOrWarmColors() throws IOException {
        for (Path stylesheet : new Path[] {BASE_CSS, LIGHT_CSS}) {
            Matcher colors = Pattern.compile("#([0-9a-fA-F]{6})(?:[0-9a-fA-F]{2})?")
                .matcher(read(stylesheet));
            while (colors.find()) {
                String color = colors.group(1);
                int red = Integer.parseInt(color.substring(0, 2), 16);
                int green = Integer.parseInt(color.substring(2, 4), 16);
                int blue = Integer.parseInt(color.substring(4, 6), 16);
                Assertions.assertTrue(red >= green && green >= blue,
                    "Color must remain neutral or warm: #" + color);
            }
        }
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String rootToken(String css, String name) {
        Matcher root = Pattern.compile("(?s)\\.root\\s*\\{([^}]*)\\}").matcher(css);
        Assertions.assertTrue(root.find(), "Theme stylesheet must define a root block");
        return declaration(root.group(1), name);
    }

    private static String declaration(String block, String name) {
        Matcher declaration = Pattern.compile("(?m)(?:^|;)\\s*" + Pattern.quote(name)
            + "\\s*:\\s*([^;]+);").matcher(block);
        Assertions.assertTrue(declaration.find(), "Missing CSS declaration: " + name);
        return declaration.group(1).trim().toLowerCase();
    }

    private static String rule(String css, String selector) {
        String source = css.replaceAll("(?s)/\\*.*?\\*/", "");
        Matcher rules = Pattern.compile("(?s)([^{}]+)\\{([^{}]*)\\}").matcher(source);
        while (rules.find()) {
            String[] selectors = rules.group(1).split(",");
            for (String candidate : selectors) {
                if (candidate.trim().equals(selector)) {
                    return rules.group(2);
                }
            }
        }
        Assertions.fail("Missing CSS rule for " + selector);
        return "";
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
}
