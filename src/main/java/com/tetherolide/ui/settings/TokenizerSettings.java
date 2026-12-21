package com.tetherolide.ui.settings;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.components.Ui;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

/** The optional local tokenizer fields and their asynchronous save. */
final class TokenizerSettings {

    private static final String PATH_KEY = "tokenizer.local.path";
    private static final String FAMILY_KEY = "tokenizer.local.family";

    private final AppState state;
    private final SettingsTaskQueue queue;
    private final TextField pathField = new TextField();
    private final TextField familyField = new TextField();
    private final Label status = Ui.status("No local tokenizer configured.");
    private final Button saveButton = Ui.button("Save tokenizer settings", "subtle-button",
        new SaveTokenizerHandler());

    TokenizerSettings(AppState stateValue, SettingsTaskQueue queueValue) {
        this.state = stateValue;
        this.queue = queueValue;
        status.setAccessibleRole(AccessibleRole.TEXT);
        configure(pathField, "Path to tokenizer.json (optional)");
        configure(familyField, "Model family key (optional; empty means all)");
        pathField.setText(state.getSettings().get(PATH_KEY, ""));
        familyField.setText(state.getSettings().get(FAMILY_KEY, ""));
    }

    private static void configure(TextField field, String prompt) {
        field.getStyleClass().add("text-field");
        field.setPromptText(prompt);
    }

    TextField pathField() {
        return pathField;
    }

    TextField familyField() {
        return familyField;
    }

    Label status() {
        return status;
    }

    Button saveButton() {
        return saveButton;
    }

    private final class SaveTokenizerHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            String path = pathField.getText() == null
                ? "" : pathField.getText().trim();
            String family = familyField.getText() == null
                ? "" : familyField.getText().trim();
            saveButton.setDisable(true);
            Ui.setStatus(status, "Saving tokenizer settings...");
            if (!queue.submit(new SaveTokenizerTask(path, family), status)) {
                saveButton.setDisable(false);
            }
        }
    }

    private final class SaveTokenizerTask implements Runnable {

        private final String path;
        private final String family;

        SaveTokenizerTask(String pathValue, String familyValue) {
            this.path = pathValue;
            this.family = familyValue;
        }

        public void run() {
            try {
                state.getSettings().put(PATH_KEY, this.path);
                state.getSettings().put(FAMILY_KEY, this.family);
                Platform.runLater(new TokenizerSaved(
                    "Saved. Restart to load the tokenizer.", null));
            } catch (RuntimeException error) {
                Platform.runLater(new TokenizerSaved(null, error.getMessage()));
            }
        }
    }

    private final class TokenizerSaved implements Runnable {

        private final String message;
        private final String error;

        TokenizerSaved(String messageValue, String errorValue) {
            this.message = messageValue;
            this.error = errorValue;
        }

        public void run() {
            saveButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(status, "Could not save: " + this.error);
            } else {
                Ui.setStatusSuccess(status, this.message);
            }
        }
    }
}
