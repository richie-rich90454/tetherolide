package com.tetherolide.ui.settings;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Local settings. Changes never require a cloud account or telemetry. */
public class SettingsView {

    private static final String CODEX_KEY = "harness.codex.executable";
    private static final String OPEN_CODE_KEY = "harness.opencode.url";
    private static final String CLAUDE_KEY = "harness.claude.executable";
    private static final String ACP_KEY = "harness.acp.executable";

    private final ScrollPane root = new ScrollPane();
    private final AppState state;
    private final CheckBox lightTheme = new CheckBox("Use light theme");
    private final CheckBox fallback = new CheckBox("Allow transparent model fallback");
    private final TextField codexField = new TextField();
    private final TextField openCodeField = new TextField();
    private final TextField claudeField = new TextField();
    private final TextField acpField = new TextField();
    private final Label saveStatus = Ui.muted("");

    public SettingsView(AppState stateValue) {
        this.state = stateValue;
        lightTheme.setSelected("light".equals(state.getTheme()));
        fallback.setSelected(state.getProviders().isFallbackEnabled());
        lightTheme.setOnAction(new ThemeHandler());
        fallback.setOnAction(new FallbackHandler());
        codexField.getStyleClass().add("text-field");
        openCodeField.getStyleClass().add("text-field");
        claudeField.getStyleClass().add("text-field");
        acpField.getStyleClass().add("text-field");
        codexField.setPromptText("Path to the Codex executable");
        openCodeField.setPromptText("OpenCode server URL");
        claudeField.setPromptText("Path to the Claude Code executable");
        acpField.setPromptText("Path to the ACP executable");
        codexField.setText(state.getSettings().get(CODEX_KEY, ""));
        openCodeField.setText(state.getSettings().get(OPEN_CODE_KEY, ""));
        claudeField.setText(state.getSettings().get(CLAUDE_KEY, ""));
        acpField.setText(state.getSettings().get(ACP_KEY, ""));
    }

    public Parent root() {
        root.getStyleClass().add("page");
        root.setFitToWidth(true);

        VBox inner = new VBox(18);
        inner.getStyleClass().add("page-inner");
        inner.setMaxWidth(1100);
        inner.setPadding(new Insets(24));
        inner.getChildren().add(new PageHeader("Settings",
            "Local preferences, optional harnesses and data location", null));
        inner.getChildren().add(new SectionCard("Appearance and routing",
            "Both switches take effect immediately; no account is required.", behavior()));
        inner.getChildren().add(new SectionCard("Optional harnesses",
            "Paths and URLs are stored locally. Restart to register any change.", harnesses()));
        inner.getChildren().add(new SectionCard("Data and privacy",
            "No mandatory cloud backend and no telemetry.", privacy()));
        inner.getChildren().add(com.tetherolide.ui.accessibility.KeyboardGuide.build());

        root.setContent(inner);
        return root;
    }

    private VBox behavior() {
        VBox box = new VBox(8);
        box.getChildren().add(lightTheme);
        box.getChildren().add(fallback);
        box.getChildren().add(Ui.muted(
            "With fallback enabled, an unavailable model may be replaced by a discovered "
            + "model. Tetherolide discloses the substitution instead of hiding it."));
        return box;
    }

    private GridPane harnesses() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);
        ColumnConstraints labels = new ColumnConstraints();
        labels.setHgrow(Priority.NEVER);
        ColumnConstraints fields = new ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().add(labels);
        grid.getColumnConstraints().add(fields);
        grid.add(new Label("Codex executable"), 0, 0);
        grid.add(codexField, 1, 0);
        grid.add(new Label("OpenCode URL"), 0, 1);
        grid.add(openCodeField, 1, 1);
        grid.add(new Label("Claude Code executable"), 0, 2);
        grid.add(claudeField, 1, 2);
        grid.add(new Label("ACP executable"), 0, 3);
        grid.add(acpField, 1, 3);
        grid.add(new HBox(8,
            Ui.button("Save harness settings", "primary-button", new SaveHarnessHandler()),
            saveStatus), 1, 4);
        return grid;
    }

    private VBox privacy() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted("Data directory: " + state.getDataDirectory().toString()));
        box.getChildren().add(Ui.muted("Workspace: " + state.getWorkspace().toString()));
        box.getChildren().add(Ui.muted(
            "Conversations, settings and credentials stay on this device."));
        box.getChildren().add(Ui.muted(
            "Credentials are encrypted at rest and API keys are never displayed after entry."));
        box.getChildren().add(Ui.muted(
            "Requests leave this device only when you send them to a configured provider."));
        return box;
    }

    // Mirrors MainShell.ThemeHandler so the header switch and this check box stay in sync.
    private class ThemeHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Scene scene = root.getScene();
            if (scene == null) {
                return;
            }
            String light = getClass().getResource("/styles/light.css").toExternalForm();
            boolean isLight = scene.getStylesheets().contains(light);
            state.setTheme(isLight ? "dark" : "light");
            if (isLight) {
                scene.getStylesheets().remove(light);
            } else {
                scene.getStylesheets().add(light);
            }
        }
    }

    private class FallbackHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            state.getProviders().setFallbackEnabled(fallback.isSelected());
        }
    }

    private class SaveHarnessHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            try {
                state.getSettings().put(CODEX_KEY, codexField.getText());
                state.getSettings().put(OPEN_CODE_KEY, openCodeField.getText());
                state.getSettings().put(CLAUDE_KEY, claudeField.getText());
                state.getSettings().put(ACP_KEY, acpField.getText());
                saveStatus.setText("Saved. Restart to apply changes.");
            } catch (Exception error) {
                saveStatus.setText("Could not save: " + error.getMessage());
            }
        }
    }
}
