package com.tetherolide.ui.integrations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The Integrations stylesheet must stay scoped and token-driven so both themes apply. */
public final class WorkspaceIntegrationsStylesTest {

    @Test
    public void pageStylesUseSemanticTokensAndNoLiteralColors() throws IOException {
        String css = new String(Files.readAllBytes(Paths.get(
            "src/main/resources/styles/workspace-integrations.css")), StandardCharsets.UTF_8);
        Assertions.assertTrue(css.contains("#integrations-workspace"),
            "Rules must be scoped to the Integrations workspace id");
        Assertions.assertTrue(css.contains("-t-"),
            "Colors must come from the semantic theme tokens");
        Assertions.assertFalse(css.matches("(?s).*#[0-9a-fA-F]{6}.*"),
            "A literal hex color would not follow the light theme");
    }
}
