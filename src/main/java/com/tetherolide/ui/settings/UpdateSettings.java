package com.tetherolide.ui.settings;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.update.UpdateCheckResult;
import com.tetherolide.update.UpdateService;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

/** The update manifest URL and the manual check, both kept off the JavaFX thread. */
final class UpdateSettings {

    private final AppState state;
    private final SettingsTaskQueue queue;
    private final TextField urlField = new TextField();
    private final Label urlStatus = Ui.status("No update manifest URL is configured.");
    private final Label versionLabel = Ui.muted("");
    private final Label result = Ui.status("No update check has run.");
    private final Button saveUrlButton = Ui.button("Save update URL", "primary-button",
        new SaveUpdateUrlHandler());
    private final Button checkButton = Ui.button("Check now", "subtle-button",
        new CheckUpdatesHandler());

    UpdateSettings(AppState stateValue, SettingsTaskQueue queueValue) {
        this.state = stateValue;
        this.queue = queueValue;
        urlStatus.setAccessibleRole(AccessibleRole.TEXT);
        result.setAccessibleRole(AccessibleRole.TEXT);
        urlField.getStyleClass().add("text-field");
        urlField.setPromptText("https://example.com/update-manifest.txt");
        versionLabel.setText("Current version: " + state.getUpdates().getCurrentVersion());
        FocusSupport.install(checkButton, "Check for updates");
        queue.submit(new LoadUpdateUrlTask(), urlStatus);
    }

    TextField urlField() {
        return urlField;
    }

    Label urlStatus() {
        return urlStatus;
    }

    Label versionLabel() {
        return versionLabel;
    }

    Label result() {
        return result;
    }

    Button saveUrlButton() {
        return saveUrlButton;
    }

    Button checkButton() {
        return checkButton;
    }

    private void markUrlField(boolean invalid) {
        if (invalid) {
            if (!urlField.getStyleClass().contains("field-error")) {
                urlField.getStyleClass().add("field-error");
            }
        } else {
            urlField.getStyleClass().remove("field-error");
        }
    }

    private final class SaveUpdateUrlHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String value = urlField.getText().trim();
            String problem = SettingsView.validateUpdateUrl(value);
            if (problem != null) {
                markUrlField(true);
                urlField.setAccessibleHelp(problem);
                Ui.setStatusError(urlStatus, "Update manifest URL " + problem + ".");
                urlStatus.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
                return;
            }
            markUrlField(false);
            urlField.setAccessibleHelp(null);
            saveUrlButton.setDisable(true);
            Ui.setStatus(urlStatus, "Saving...");
            if (!queue.submit(new SaveUpdateUrlTask(value), urlStatus)) {
                saveUrlButton.setDisable(false);
            }
        }
    }

    private final class CheckUpdatesHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            checkButton.setDisable(true);
            Ui.setStatus(result, "Checking the release manifest...");
            if (!queue.submit(new CheckUpdatesTask(), result)) {
                checkButton.setDisable(false);
            }
        }
    }

    // SettingRepository reads and writes a database row, so it stays off the JavaFX thread.
    private final class LoadUpdateUrlTask implements Runnable {
        public void run() {
            try {
                String url = state.getUpdates().getManifestUrl();
                Platform.runLater(new UpdateUrlLoaded(url, null));
            } catch (Exception error) {
                Platform.runLater(new UpdateUrlLoaded("",
                    "Could not load the update URL: " + error.getMessage()));
            }
        }
    }

    private final class UpdateUrlLoaded implements Runnable {
        private final String url;
        private final String error;

        UpdateUrlLoaded(String urlValue, String errorValue) {
            this.url = urlValue;
            this.error = errorValue;
        }

        public void run() {
            urlField.setText(this.url);
            if (this.error != null) {
                Ui.setStatusError(urlStatus, this.error);
            } else if (this.url.length() == 0) {
                Ui.setStatus(urlStatus, "No update manifest URL is configured.");
            } else {
                Ui.setStatus(urlStatus, "Configured URL: " + this.url);
            }
        }
    }

    private final class SaveUpdateUrlTask implements Runnable {
        private final String url;

        SaveUpdateUrlTask(String urlValue) {
            this.url = urlValue;
        }

        public void run() {
            try {
                state.getSettings().put(UpdateService.MANIFEST_URL_KEY, this.url);
                Platform.runLater(new UpdateUrlSaved(this.url, null));
            } catch (Exception error) {
                Platform.runLater(new UpdateUrlSaved(this.url, error.getMessage()));
            }
        }
    }

    private final class UpdateUrlSaved implements Runnable {
        private final String url;
        private final String error;

        UpdateUrlSaved(String urlValue, String errorValue) {
            this.url = urlValue;
            this.error = errorValue;
        }

        public void run() {
            saveUrlButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(urlStatus, "Could not save: " + this.error);
            } else if (this.url.length() == 0) {
                Ui.setStatusSuccess(urlStatus, "Cleared. Update checks are now disabled.");
            } else {
                Ui.setStatusSuccess(urlStatus, "Configured URL: " + this.url);
            }
        }
    }

    // The network call and manifest parsing run here, never on the JavaFX thread.
    private final class CheckUpdatesTask implements Runnable {
        public void run() {
            UpdateCheckResult updateResult;
            try {
                updateResult = state.getUpdates().check();
            } catch (RuntimeException error) {
                updateResult = UpdateCheckResult.unavailable(
                    state.getUpdates().getCurrentVersion(),
                    "Update check failed: " + error.getMessage());
            }
            Platform.runLater(new UpdateCheckFinished(updateResult));
        }
    }

    private final class UpdateCheckFinished implements Runnable {
        private final UpdateCheckResult updateResult;

        UpdateCheckFinished(UpdateCheckResult resultValue) {
            this.updateResult = resultValue;
        }

        public void run() {
            checkButton.setDisable(false);
            UpdateCheckResult.Status status = this.updateResult.getStatus();
            if (status == UpdateCheckResult.Status.AVAILABLE
                    || status == UpdateCheckResult.Status.UP_TO_DATE) {
                Ui.setStatusSuccess(result, this.updateResult.getMessage());
            } else if (status == UpdateCheckResult.Status.UNAVAILABLE) {
                Ui.setStatusError(result, this.updateResult.getMessage());
            } else {
                Ui.setStatus(result, this.updateResult.getMessage());
            }
        }
    }
}
