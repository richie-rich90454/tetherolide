package com.tetherolide.ui.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The category rail marks selection with a tint and weight, not a left bar. */
public final class WorkspaceSettingsStylesTest {

    private static final String CSS =
        "src/main/resources/styles/workspace-settings.css";

    @Test
    public void selectedCategoryHasNoLeftAccentBar() throws IOException {
        String css = read();
        Assertions.assertFalse(css.contains("-fx-border-width: 0 0 0 2"),
            "A left accent bar on the selected category is the pattern being removed");
        int selected = css.indexOf(".settings-category-list .list-cell:filled:selected");
        Assertions.assertTrue(selected >= 0, "Selected category rule must exist");
        String rule = css.substring(selected, css.indexOf('}', selected));
        Assertions.assertTrue(rule.contains("-fx-background-color: -t-accent-soft"));
        Assertions.assertTrue(rule.contains("-fx-font-weight: 600"));
        Assertions.assertTrue(rule.contains("-fx-text-fill: -t-accent-strong"));
    }

    @Test
    public void placeholdersUseReadableTextToken() throws IOException {
        String css = read();
        int placeholder = css.indexOf(".settings-content .placeholder .label");
        Assertions.assertTrue(placeholder >= 0, "Placeholder rule must exist");
        String rule = css.substring(placeholder, css.indexOf('}', placeholder));
        Assertions.assertTrue(rule.contains("-fx-text-fill: -t-text-secondary"));
    }

    @Test
    public void stylesUseSemanticTokensAndNoLiteralColors() throws IOException {
        String css = read();
        Assertions.assertTrue(css.contains("-t-"));
        Assertions.assertFalse(css.matches("(?s).*#[0-9a-fA-F]{6}.*"),
            "A literal hex color would not follow the light theme");
    }

    private static String read() throws IOException {
        return new String(Files.readAllBytes(Paths.get(CSS)), StandardCharsets.UTF_8);
    }
}
