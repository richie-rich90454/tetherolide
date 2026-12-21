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

/**
 * Guards the application-wide typography, geometry and theme contrast contract.
 *
 * <p>The palette rule is deliberately a <em>neutral-or-warm</em> contract rather
 * than the earlier "red >= green >= blue" rule. A mature desktop palette needs
 * true neutral greys (r == g == b) and near-neutral tints, and both of those
 * satisfy the old ordering only by accident. The contract now accepts a colour
 * when it is warm (red >= green >= blue) or neutral (the largest channel spread
 * is at most {@link #NEUTRAL_SPREAD}). Saturated cool hues, especially purple,
 * still fail. The change is documented in docs/UI_DESIGN_SYSTEM.md.</p>
 */
public class ThemeStylesTest {

    private static final Path BASE_CSS = Paths.get("src/main/resources/styles/app.css");
    private static final Path LIGHT_CSS = Paths.get("src/main/resources/styles/light.css");
    private static final int NEUTRAL_SPREAD = 24;

    /** Every semantic token the design system promises in both themes. */
    private static final String[] REQUIRED_TOKENS = {
        "-t-canvas", "-t-bg", "-t-chrome", "-t-panel", "-t-surface", "-t-elevated",
        "-t-input-bg", "-t-dialog", "-t-hover", "-t-border", "-t-separator",
        "-t-text", "-t-text-secondary", "-t-muted", "-t-disabled",
        "-t-accent", "-t-accent-hover", "-t-accent-strong", "-t-accent-soft",
        "-t-strong-foreground", "-t-selection-bg", "-t-selection-fg", "-t-focus",
        "-t-error", "-t-warning", "-t-success",
        "-t-action", "-t-action-hover", "-t-nav-selected",
        "-t-library-selected", "-t-library-selected-foreground",
        "-t-message-user", "-t-approval-surface", "-t-row-alternate",
        "-t-positive", "-t-danger", "-t-shadow"
    };

    @Test
    public void typographyRolesAndRestrainedRadiiAreDocumented() throws IOException {
        String base = read(BASE_CSS);
        String light = read(LIGHT_CSS);

        Matcher fonts = Pattern.compile("(?m)^\\s*-fx-font-family\\s*:\\s*([^;]+);")
            .matcher(base);
        int uiFonts = 0;
        int monoFonts = 0;
        while (fonts.find()) {
            String family = fonts.group(1).trim();
            if ("\"Noto Sans\"".equals(family)) {
                uiFonts++;
            } else if ("\"Consolas\", \"Menlo\", \"DejaVu Sans Mono\", monospace".equals(family)) {
                monoFonts++;
            } else {
                Assertions.fail("Undocumented font family: " + family);
            }
        }
        Assertions.assertTrue(uiFonts > 0, "The UI font must be the bundled Noto Sans");
        Assertions.assertTrue(monoFonts > 0, "Code must use the documented monospace stack");
        Assertions.assertEquals("gray", declaration(rule(base, "*"),
            "-fx-font-smoothing-type"),
            "All text must use grayscale smoothing to avoid colored subpixel fringes");
        Assertions.assertTrue(Files.isRegularFile(Paths.get(
            "src/main/resources/fonts/NotoSans-Variable.ttf")));

        String shared = rule(base, "*");
        Assertions.assertFalse(Pattern.compile("(?m)^\\s*-fx-(?:background|border)-radius")
            .matcher(shared).find(),
            "There is no global radius; each control declares its own geometry");
        Assertions.assertFalse(Pattern.compile("(?m)^\\s*-fx-(?:background|border)-radius")
            .matcher(light).find(),
            "The light theme must not override shared geometry");

        Assertions.assertEquals("4", declaration(rule(base, ".button"),
            "-fx-background-radius"), "Standard controls use the 4px radius");
        Assertions.assertEquals("6", declaration(rule(base, ".card"),
            "-fx-background-radius"), "Cards use the 6px structural radius");
        Assertions.assertEquals("8", declaration(rule(base, ".dialog-pane"),
            "-fx-background-radius"), "Dialogs use the 8px radius");
        Assertions.assertEquals("3", declaration(rule(base, ".library-tag"),
            "-fx-background-radius"), "Tags use the 3px radius");
        Assertions.assertEquals("24", declaration(rule(base, ".library-tag"),
            "-fx-min-height"), "Tags stay short instead of becoming capsules");

        Matcher radii = Pattern.compile(
            "(?m)^\\s*-fx-(?:background|border)-radius\\s*:\\s*([^;]+);").matcher(base);
        while (radii.find()) {
            String[] values = radii.group(1).trim().split("\\s+");
            for (int index = 0; index < values.length; index++) {
                int value = Integer.parseInt(values[index]);
                Assertions.assertTrue(value <= 10,
                    "Radii above 10px read as web pills: " + values[index]);
            }
        }
    }

    @Test
    public void themesKeepAnchoredCanvasAndReadableSelectedNavigationIcons() throws IOException {
        String dark = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        // The dark canvas is a layered neutral, not pure black.
        Assertions.assertEquals("#1c1a17", rootToken(dark, "-fx-background"));
        Assertions.assertEquals("#1c1a17", rootToken(dark, "-t-canvas"));
        Assertions.assertEquals("#201e1b", rootToken(dark, "-t-bg"));
        Assertions.assertEquals("#ffffff", rootToken(light, "-fx-background"));
        Assertions.assertEquals("#ffffff", rootToken(light, "-t-canvas"));
        Assertions.assertEquals("#f7f5f1", rootToken(light, "-t-bg"),
            "Light content is warm paper, not blinding white");
        Assertions.assertNotEquals(rootToken(light, "-t-canvas"),
            rootToken(light, "-t-bg"), "Light chrome and content must be distinguishable");
        Assertions.assertNotEquals(rootToken(light, "-t-chrome"),
            rootToken(light, "-t-bg"), "Light chrome and content must be distinguishable");
        Assertions.assertNotEquals(rootToken(dark, "-t-panel"),
            rootToken(dark, "-t-bg"), "Dark raised surfaces must be layered above the canvas");

        String darkForeground = rootToken(dark, "-t-strong-foreground");
        String darkSurface = rootToken(dark, "-t-nav-selected");
        String lightForeground = rootToken(light, "-t-strong-foreground");
        String lightSurface = rootToken(light, "-t-nav-selected");
        Assertions.assertTrue(contrastRatio(darkForeground, darkSurface) >= 4.5,
            "Dark selected navigation must meet readable contrast");
        Assertions.assertTrue(contrastRatio(lightForeground, lightSurface) >= 4.5,
            "Light selected navigation must meet readable contrast");

        String shell = read(Paths.get(
            "src/main/resources/styles/workspace-shell.css"));
        String darkStroke = rule(shell, ".nav-button:selected .icon .icon-stroke");
        String darkFill = rule(shell, ".nav-button:selected .icon .icon-fill");
        Assertions.assertEquals("-t-accent", declaration(darkStroke, "-fx-stroke"));
        Assertions.assertEquals("-t-accent", declaration(darkFill, "-fx-fill"));
        Assertions.assertTrue(contrastRatio(rootToken(dark, "-t-accent"),
            rootToken(dark, "-t-bg")) >= 3.0,
            "The dark selected underline and icon must stay visible on the canvas");
        Assertions.assertTrue(contrastRatio(rootToken(light, "-t-accent"),
            rootToken(light, "-t-bg")) >= 3.0,
            "The light selected underline and icon must stay visible on the paper");
    }

    @Test
    public void selectedMoreWorkspaceKeepsItsLabelAndArrowReadable() throws IOException {
        String dark = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        String shell = read(Paths.get(
            "src/main/resources/styles/workspace-shell.css"));
        String selectedLabel = rule(shell, ".nav-more.nav-selected .label");
        String selectedArrow = rule(shell, ".nav-more.nav-selected .arrow");
        Assertions.assertEquals("-t-text", declaration(selectedLabel, "-fx-text-fill"));
        Assertions.assertEquals("-t-accent",
            declaration(selectedArrow, "-fx-background-color"));

        Assertions.assertTrue(contrastRatio(rootToken(dark, "-t-strong-foreground"),
            rootToken(dark, "-t-nav-selected")) >= 4.5);
        Assertions.assertTrue(contrastRatio(rootToken(light, "-t-strong-foreground"),
            rootToken(light, "-t-nav-selected")) >= 4.5);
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

        Assertions.assertFalse(light.contains(".table-row-cell:empty"),
            "The light palette must inherit the shared empty-row treatment");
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
        String[] selectedLibrarySelectors = {".library-home.active"};
        for (String selector : selectedLibrarySelectors) {
            assertLibraryIconRules(dark, selector);
        }

        Assertions.assertEquals("-t-library-selected-foreground", declaration(
            rule(dark, ".library-home.active .icon .icon-stroke"), "-fx-stroke"));
        Assertions.assertEquals("-t-library-selected-foreground", declaration(
            rule(dark, ".library-home.active .icon .icon-fill"), "-fx-fill"));
        Assertions.assertEquals("-t-library-selected", declaration(
            rule(dark, ".library-home.active"), "-fx-background-color"));
        Assertions.assertTrue(contrastRatio(rootToken(dark, "-t-text"),
            rootToken(dark, "-t-library-selected")) >= 4.5,
            "Dark Library sidebar selection must remain readable and distinct from the top tab");
        Assertions.assertTrue(contrastRatio(rootToken(light, "-t-library-selected-foreground"),
            rootToken(light, "-t-library-selected")) >= 4.5,
            "Light Library sidebar selection must keep its icon and label readable");
    }

    @Test
    public void screenshotThemeChangesKeepTheSettingsControlInSync() throws IOException {
        String capture = read(Paths.get("scripts/screenshots/Capture.java"));
        String manager = read(Paths.get("src/main/java/com/tetherolide/ui/theme/ThemeManager.java"));
        Assertions.assertTrue(Pattern.compile(
            "ThemeManager\\.setTheme\\(scene, \\w+, shot\\.light \\? \"light\" : \"dark\"\\)")
            .matcher(capture).find(),
            "Theme captures must use the application theme path so Settings reflects each image");
        Assertions.assertFalse(Pattern.compile("state\\.setTheme\\(shot\\.light")
            .matcher(capture).find(),
            "Direct theme mutation bypasses bound controls and can produce misleading captures");
        Assertions.assertTrue(capture.contains("assertSettingsThemeMatchesCapture()"),
            "Settings captures must verify the visible theme control before saving the image");
        Assertions.assertTrue(Pattern.compile("areThemeControlsSynchronized\\(\\w+(\\.\\w+)*\\)")
            .matcher(capture).find(),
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
        Assertions.assertEquals("-t-library-selected-foreground",
            declaration(activeOutline, "-fx-stroke"));
        Assertions.assertFalse(hasDeclaration(activeOutline, "-fx-fill"),
            "Selecting a Library category must not fill its outline icon");

        String activeFill = rule(dark, ".library-nav-item.active .icon .icon-fill");
        Assertions.assertEquals("-t-library-selected-foreground",
            declaration(activeFill, "-fx-fill"));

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

    @Test
    public void bothThemesStyleCheckboxAndNativeControlStatesExplicitly() throws IOException {
        String dark = read(BASE_CSS);
        String light = lightStylesheet();
        for (String stylesheet : new String[] {dark, light}) {
            Assertions.assertEquals("-t-text", declaration(
                rule(stylesheet, ".check-box"), "-fx-text-fill"));
            Assertions.assertEquals("-t-elevated", declaration(
                rule(stylesheet, ".check-box .box"), "-fx-background-color"));
            Assertions.assertEquals("-t-muted", declaration(
                rule(stylesheet, ".check-box .box"), "-fx-border-color"));
            Assertions.assertEquals("-t-focus", declaration(
                rule(stylesheet, ".check-box:focused .box"), "-fx-border-color"));
            Assertions.assertEquals("-t-action", declaration(rule(stylesheet,
                ".check-box:selected .box"),
                "-fx-background-color"));
            Assertions.assertEquals("-t-strong-foreground", declaration(rule(stylesheet,
                ".check-box:selected .mark"),
                "-fx-background-color"));
            Assertions.assertTrue(contrastRatio(rootToken(stylesheet, "-t-strong-foreground"),
                rootToken(stylesheet, "-t-action")) >= 4.5,
                "Selected checkbox marks must remain readable against the action color");

            Assertions.assertEquals("-t-muted", declaration(rule(stylesheet,
                ".combo-box .arrow"), "-fx-background-color"));
            Assertions.assertEquals("-t-disabled", declaration(rule(stylesheet,
                ".combo-box:disabled .arrow"), "-fx-background-color"));
            Assertions.assertEquals("1", declaration(rule(stylesheet,
                ".combo-box:disabled"), "-fx-opacity"));
            Assertions.assertEquals("-t-disabled", declaration(rule(stylesheet,
                ".text-field:disabled .text"), "-fx-fill"));
        }
    }

    @Test
    public void themeColorsAreDefinedOnlyByCentralPaletteTokens() throws IOException {
        for (Path stylesheet : new Path[] {BASE_CSS, LIGHT_CSS}) {
            String source = read(stylesheet);
            String outsideRoot = source.replaceAll("(?s)\\.root\\s*\\{[^}]*\\}", "");
            Assertions.assertFalse(Pattern.compile("#[0-9a-fA-F]{3,8}")
                .matcher(outsideRoot).find(),
                "Theme-specific component colors must come from root tokens: " + stylesheet);
        }
    }

    @Test
    public void selectedDestinationsAndActionsMeetContrastInBothThemes() throws IOException {
        String dark = read(BASE_CSS);
        String light = lightStylesheet();
        for (String stylesheet : new String[] {dark, light}) {
            Assertions.assertTrue(contrastRatio(rootToken(stylesheet,
                "-t-library-selected-foreground"), rootToken(stylesheet,
                    "-t-library-selected")) >= 4.5,
                "The selected Library destination must remain readable");
            assertLibraryIconRules(stylesheet, ".library-nav-item.active");
            Assertions.assertTrue(contrastRatio(rootToken(stylesheet,
                "-t-library-selected"), rootToken(stylesheet, "-t-bg")) >= 3.0,
                "A selected Library row must be visually distinct from its background");
            Assertions.assertTrue(contrastRatio(rootToken(stylesheet, "-t-accent"),
                rootToken(stylesheet, "-t-bg")) >= 3.0,
                "The selected navigation underline must stay visible");
            Assertions.assertEquals("-t-action", declaration(rule(stylesheet,
                ".primary-button"), "-fx-background-color"));
            Assertions.assertTrue(contrastRatio(rootToken(stylesheet,
                "-t-strong-foreground"), rootToken(stylesheet, "-t-action")) >= 4.5,
                "Primary action icons and labels must contrast with their shared fill");
        }
    }

    @Test
    public void popupsDialogsAndSelectedRowsUseReadableThemeTokens() throws IOException {
        for (String stylesheet : new String[] {read(BASE_CSS), lightStylesheet()}) {
            Assertions.assertEquals("-t-dialog", declaration(rule(stylesheet,
                ".dialog-pane"), "-fx-background-color"));
            Assertions.assertEquals("-t-border", declaration(rule(stylesheet,
                ".dialog-pane"), "-fx-border-color"));
            Assertions.assertEquals("-t-text", declaration(rule(stylesheet,
                ".dialog-pane .label"), "-fx-text-fill"));
            Assertions.assertEquals("-t-panel", declaration(rule(stylesheet,
                ".context-menu"), "-fx-background-color"));
            Assertions.assertEquals("-t-text", declaration(rule(stylesheet,
                ".menu-item .label"), "-fx-text-fill"));
            Assertions.assertEquals("-t-elevated", declaration(rule(stylesheet,
                ".menu-item:hover"), "-fx-background-color"));
            Assertions.assertEquals("-t-accent-soft", declaration(rule(stylesheet,
                ".table-row-cell:selected"), "-fx-background-color"));
            Assertions.assertEquals("-t-text", declaration(rule(stylesheet,
                ".table-row-cell:selected .table-cell"), "-fx-text-fill"));
            Assertions.assertTrue(contrastRatio(rootToken(stylesheet, "-t-text"),
                rootToken(stylesheet, "-t-accent-soft")) >= 4.5,
                "Selected table rows must preserve readable text in both themes");
        }
    }

    @Test
    public void semanticTokensAreCompleteInBothThemes() throws IOException {
        String base = read(BASE_CSS);
        String light = read(LIGHT_CSS);
        for (int index = 0; index < REQUIRED_TOKENS.length; index++) {
            String name = REQUIRED_TOKENS[index];
            Assertions.assertTrue(Pattern.compile("(?m)^\\s*" + Pattern.quote(name) + "\\s*:")
                .matcher(base).find(), "Dark theme is missing token " + name);
            Assertions.assertTrue(Pattern.compile("(?m)^\\s*" + Pattern.quote(name) + "\\s*:")
                .matcher(light).find(), "Light theme must override token " + name);
        }

        Matcher referenced = Pattern.compile("-t-[a-z0-9-]+").matcher(base);
        List<String> seen = new ArrayList<String>();
        String lightRoot = latestRoot(light);
        while (referenced.find()) {
            String name = referenced.group();
            if (!seen.contains(name)) {
                seen.add(name);
                Assertions.assertTrue(Pattern.compile("(?m)^\\s*" + Pattern.quote(name)
                    + "\\s*:").matcher(lightRoot).find(),
                    "Light theme does not define referenced token " + name);
            }
        }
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
        Assertions.assertEquals("-t-library-selected-foreground",
            declaration(outline, "-fx-stroke"));
        Assertions.assertFalse(hasDeclaration(outline, "-fx-fill"),
            "Selected Library outline icons must stay hollow: " + selector);

        String filled = rule(stylesheet, selector + " .icon .icon-fill");
        Assertions.assertEquals("-t-library-selected-foreground",
            declaration(filled, "-fx-fill"));
    }

    private static boolean hasDeclaration(String block, String name) {
        return Pattern.compile("(?m)(?:^|;)\\s*" + Pattern.quote(name) + "\\s*:")
            .matcher(block).find();
    }

    @Test
    public void themePaletteStaysNeutralOrWarm() throws IOException {
        for (Path stylesheet : new Path[] {BASE_CSS, LIGHT_CSS}) {
            Matcher colors = Pattern.compile("#([0-9a-fA-F]{6})(?:[0-9a-fA-F]{2})?")
                .matcher(read(stylesheet));
            while (colors.find()) {
                String color = colors.group(1);
                int red = Integer.parseInt(color.substring(0, 2), 16);
                int green = Integer.parseInt(color.substring(2, 4), 16);
                int blue = Integer.parseInt(color.substring(4, 6), 16);
                boolean warm = red >= green && green >= blue;
                int spread = Math.max(red, Math.max(green, blue))
                    - Math.min(red, Math.min(green, blue));
                boolean neutral = spread <= NEUTRAL_SPREAD;
                Assertions.assertTrue(warm || neutral,
                    "Color must stay neutral or warm (spread " + spread + "): #" + color);
            }
        }
    }

    private static String latestRoot(String css) {
        Matcher root = Pattern.compile("(?s)\\.root\\s*\\{([^}]*)\\}").matcher(css);
        String latest = null;
        while (root.find()) {
            latest = root.group(1);
        }
        return latest == null ? "" : latest;
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String rootToken(String css, String name) {
        String latestRoot = latestRoot(css);
        Assertions.assertNotNull(latestRoot, "Theme stylesheet must define a root block");
        return declaration(latestRoot, name);
    }

    private static String lightStylesheet() throws IOException {
        return read(BASE_CSS) + "\n" + read(LIGHT_CSS);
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
            for (int index = 0; index < selectors.length; index++) {
                if (selectors[index].trim().equals(selector)) {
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
