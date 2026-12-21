package com.tetherolide.ui.theme;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the cascade, contrast and valid-property fixes in the shared stylesheets. */
class ThemeDefectsTest {

    private static final Path APP = Paths.get("src/main/resources/styles/app.css");
    private static final Path LIGHT = Paths.get("src/main/resources/styles/light.css");
    private static final Path SHELL =
        Paths.get("src/main/resources/styles/workspace-shell.css");
    private static final Path CHAT =
        Paths.get("src/main/resources/styles/workspace-chat.css");

    @Test
    void focusRingWinsOverDefaultAndCancelEmphasis() throws IOException {
        String css = read(APP);
        Assertions.assertEquals("-t-focus",
            declaration(rule(css, ".button:default:focused"), "-fx-border-color"));
        Assertions.assertEquals("-t-focus",
            declaration(rule(css, ".button:cancel:focused"), "-fx-border-color"));
        Assertions.assertTrue(css.indexOf(".button:cancel:hover")
            < css.indexOf(".button:default:focused"),
            "The focus ring has equal specificity, so it must be declared last");
    }

    @Test
    void tonedChipsKeepTheirSemanticColor() throws IOException {
        String css = read(APP);
        Assertions.assertEquals("-t-success",
            declaration(rule(css, ".chip.status-success"), "-fx-text-fill"));
        Assertions.assertEquals("-t-error",
            declaration(rule(css, ".chip.status-error"), "-fx-text-fill"));
    }

    @Test
    void markdownBlocksUseFontPropertiesAndChildTextColors() throws IOException {
        String css = read(APP);
        String chat = read(CHAT);
        for (int level = 1; level <= 6; level++) {
            Assertions.assertFalse(rule(css, ".md-heading-" + level).contains("-fx-fill"),
                "TextFlow ignores -fx-fill on heading " + level);
        }
        Assertions.assertFalse(rule(css, ".md-paragraph").contains("-fx-fill"),
            "TextFlow ignores -fx-fill on paragraphs");
        Assertions.assertEquals("-t-muted",
            declaration(rule(css, ".md-quote .md-text"), "-fx-fill"));
        Assertions.assertFalse(rule(chat, ".md-inline-code").contains("-fx-background"),
            "A Text node ignores background, radius and padding");
        Assertions.assertEquals("-t-muted",
            declaration(rule(chat, ".md-code-lang"), "-fx-fill"));
    }

    @Test
    void syntaxTokensAreThemeTokensWithReadableContrast() throws IOException {
        String dark = read(APP);
        String light = read(LIGHT);
        String[] names = {
            "-t-code-keyword", "-t-code-string", "-t-code-comment", "-t-code-number"
        };
        for (int index = 0; index < names.length; index++) {
            Assertions.assertTrue(contrastRatio(rootToken(dark, names[index]),
                rootToken(dark, "-t-surface")) >= 4.5,
                "Dark code token must stay readable: " + names[index]);
            Assertions.assertTrue(contrastRatio(rootToken(light, names[index]),
                rootToken(light, "-t-surface")) >= 4.5,
                "Light code token must stay readable: " + names[index]);
        }
        Assertions.assertEquals("-t-code-keyword",
            declaration(rule(dark, ".md-code-keyword"), "-fx-fill"));
    }

    @Test
    void overlayAndNonTextChromeMeetContrast() throws IOException {
        String dark = read(APP);
        Assertions.assertEquals("-t-overlay",
            declaration(rule(dark, ".palette-overlay"), "-fx-background-color"));
        Assertions.assertTrue(contrastRatio(rootToken(dark, "-t-hover-row"),
            rootToken(dark, "-t-panel")) >= 3.0,
            "Hover rows need perceivable contrast");
        Assertions.assertTrue(contrastRatio(rootToken(dark, "-t-scrollbar-thumb"),
            rootToken(dark, "-t-panel")) >= 3.0,
            "Scrollbar thumbs need perceivable contrast");
        Assertions.assertTrue(contrastRatio(rootToken(dark, "-t-row-alternate"),
            rootToken(dark, "-t-panel")) >= 1.1,
            "Alternate table rows must actually alternate");
    }

    @Test
    void focusedStatesAreDeclaredForChromeControls() throws IOException {
        String css = read(APP);
        String shell = read(SHELL);
        declaration(rule(css, ".tab-pane .tab:focused"), "-fx-border-color");
        declaration(rule(css, ".titled-pane:focused > .title"), "-fx-border-color");
        declaration(rule(css, ".menu-bar > .container > .menu-button:focused"),
            "-fx-border-color");
        declaration(rule(shell, ".nav-more:focused"), "-fx-border-color");
        Assertions.assertEquals("-t-focus -t-focus -t-accent -t-focus",
            declaration(rule(shell, ".nav-button:selected:focused"), "-fx-border-color"));
    }

    @Test
    void focusRulesComeAfterHoverForInputs() throws IOException {
        String css = read(APP);
        Assertions.assertTrue(css.lastIndexOf(".text-field:focused")
            > css.indexOf(".text-field:hover"),
            "Hover must not repaint a focused field");
        Assertions.assertTrue(css.indexOf(".check-box:focused:selected .box")
            > css.indexOf(".check-box:selected .box"),
            "Focus must stay visible on a selected checkbox");
    }

    @Test
    void visibilityRingIsNotOverriddenByItsReservation() throws IOException {
        String css = read(APP);
        Assertions.assertTrue(css.indexOf(".focus-border") < css.indexOf(".focus-visible"),
            "The focused ring must be declared after the transparent reservation");
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String rootToken(String css, String name) {
        Matcher root = Pattern.compile("(?s)\\.root\\s*\\{([^}]*)\\}").matcher(css);
        String latest = null;
        while (root.find()) {
            latest = root.group(1);
        }
        Assertions.assertNotNull(latest, "Theme stylesheet must define a root block");
        return declaration(latest, name);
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
