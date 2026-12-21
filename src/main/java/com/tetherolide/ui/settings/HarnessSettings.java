package com.tetherolide.ui.settings;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.Ui;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

/** Harness path and URL fields with their asynchronous load and save. */
final class HarnessSettings {

    static final String CODEX_KEY = "harness.codex.executable";
    static final String OPEN_CODE_KEY = "harness.opencode.url";
    static final String CLAUDE_KEY = "harness.claude.executable";
    static final String ACP_KEY = "harness.acp.executable";

    private final AppState state;
    private final SettingsTaskQueue queue;
    private final TextField codexField = new TextField();
    private final TextField openCodeField = new TextField();
    private final TextField claudeField = new TextField();
    private final TextField acpField = new TextField();
    private final Label harnessError = Ui.status("");
    private final Label saveStatus = Ui.status("No changes pending.");
    private final Button saveButton = Ui.button("Save harness settings", "primary-button",
        new SaveHarnessHandler());

    HarnessSettings(AppState stateValue, SettingsTaskQueue queueValue) {
        this.state = stateValue;
        this.queue = queueValue;
        harnessError.setAccessibleRole(AccessibleRole.TEXT);
        saveStatus.setAccessibleRole(AccessibleRole.TEXT);
        configure(codexField, "Path to the Codex executable");
        configure(openCodeField, "OpenCode server URL");
        configure(claudeField, "Path to the Claude Code executable");
        configure(acpField, "Path to the ACP executable");
        FocusSupport.install(saveButton, "Save harness settings");
        queue.submit(new LoadHarnessTask(), saveStatus);
    }

    private static void configure(TextField field, String prompt) {
        field.getStyleClass().add("text-field");
        field.setPromptText(prompt);
    }

    TextField codexField() {
        return codexField;
    }

    TextField openCodeField() {
        return openCodeField;
    }

    TextField claudeField() {
        return claudeField;
    }

    TextField acpField() {
        return acpField;
    }

    Label harnessError() {
        return harnessError;
    }

    Label saveStatus() {
        return saveStatus;
    }

    Button saveButton() {
        return saveButton;
    }

    private void markField(TextField field, boolean invalid, String problem) {
        if (invalid) {
            if (!field.getStyleClass().contains("field-error")) {
                field.getStyleClass().add("field-error");
            }
            field.setAccessibleHelp(problem);
        } else {
            field.getStyleClass().remove("field-error");
            field.setAccessibleHelp(null);
        }
    }

    private final class SaveHarnessHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String codex = codexField.getText();
            String openCode = openCodeField.getText();
            String claude = claudeField.getText();
            String acp = acpField.getText();
            String problem = SettingsView.validateHarness(codex, openCode, claude, acp);
            if (problem != null) {
                markField(codexField, SettingsView.validateExecutable(codex) != null, problem);
                markField(openCodeField, SettingsView.validateUrl(openCode) != null, problem);
                markField(claudeField, SettingsView.validateExecutable(claude) != null, problem);
                markField(acpField, SettingsView.validateExecutable(acp) != null, problem);
                Ui.setStatusError(harnessError, problem);
                Ui.setStatusError(saveStatus, "Fix the highlighted harness values.");
                harnessError.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
                saveStatus.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
                return;
            }
            markField(codexField, false, null);
            markField(openCodeField, false, null);
            markField(claudeField, false, null);
            markField(acpField, false, null);
            Ui.setStatus(harnessError, "");
            saveButton.setDisable(true);
            Ui.setStatus(saveStatus, "Saving...");
            if (!queue.submit(new SaveHarnessTask(codex, openCode, claude, acp), saveStatus)) {
                saveButton.setDisable(false);
            }
        }
    }

    // SettingRepository reads and writes a database row, so it stays off the JavaFX thread.
    private final class LoadHarnessTask implements Runnable {
        public void run() {
            try {
                String codex = state.getSettings().get(CODEX_KEY, "");
                String openCode = state.getSettings().get(OPEN_CODE_KEY, "");
                String claude = state.getSettings().get(CLAUDE_KEY, "");
                String acp = state.getSettings().get(ACP_KEY, "");
                Platform.runLater(new HarnessLoaded(codex, openCode, claude, acp));
            } catch (Exception error) {
                Platform.runLater(new HarnessFailed("Could not load harness settings: "
                    + error.getMessage()));
            }
        }
    }

    private final class HarnessLoaded implements Runnable {
        private final String codex;
        private final String openCode;
        private final String claude;
        private final String acp;

        HarnessLoaded(String codexValue, String openCodeValue, String claudeValue,
                      String acpValue) {
            this.codex = codexValue;
            this.openCode = openCodeValue;
            this.claude = claudeValue;
            this.acp = acpValue;
        }

        public void run() {
            codexField.setText(this.codex);
            openCodeField.setText(this.openCode);
            claudeField.setText(this.claude);
            acpField.setText(this.acp);
        }
    }

    private final class SaveHarnessTask implements Runnable {
        private final String codex;
        private final String openCode;
        private final String claude;
        private final String acp;

        SaveHarnessTask(String codexValue, String openCodeValue, String claudeValue,
                        String acpValue) {
            this.codex = codexValue;
            this.openCode = openCodeValue;
            this.claude = claudeValue;
            this.acp = acpValue;
        }

        public void run() {
            try {
                state.getSettings().put(CODEX_KEY, this.codex);
                state.getSettings().put(OPEN_CODE_KEY, this.openCode);
                state.getSettings().put(CLAUDE_KEY, this.claude);
                state.getSettings().put(ACP_KEY, this.acp);
                Platform.runLater(new HarnessSaved(null));
            } catch (Exception error) {
                Platform.runLater(new HarnessSaved(error.getMessage()));
            }
        }
    }

    private final class HarnessSaved implements Runnable {
        private final String error;

        HarnessSaved(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            saveButton.setDisable(false);
            if (error == null) {
                Ui.setStatusSuccess(saveStatus, "Saved. Restart to apply changes.");
            } else {
                Ui.setStatusError(saveStatus, "Could not save: " + error);
            }
        }
    }

    private final class HarnessFailed implements Runnable {
        private final String error;

        HarnessFailed(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            Ui.setStatusError(saveStatus, this.error);
        }
    }
}
