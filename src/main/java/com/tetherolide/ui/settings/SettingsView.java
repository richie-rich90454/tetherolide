package com.tetherolide.ui.settings;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import com.tetherolide.ui.permissions.PermissionsSection;
import com.tetherolide.ui.theme.ThemeManager;
import com.tetherolide.update.UpdateCheckResult;
import com.tetherolide.update.UpdateService;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import java.io.File;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Local settings. Changes never require a cloud account or telemetry. */
public class SettingsView {

    private static final String CODEX_KEY = "harness.codex.executable";
    private static final String OPEN_CODE_KEY = "harness.opencode.url";
    private static final String CLAUDE_KEY = "harness.claude.executable";
    private static final String ACP_KEY = "harness.acp.executable";

    private final ScrollPane root = new ScrollPane();
    private final AppState state;
    private final CheckBox lightTheme = new CheckBox("Use light theme");
    private final CheckBox systemTheme = new CheckBox("Follow the operating system theme");
    private final CheckBox fallback = new CheckBox("Allow transparent model fallback");
    private final TextField codexField = new TextField();
    private final TextField openCodeField = new TextField();
    private final TextField claudeField = new TextField();
    private final TextField acpField = new TextField();
    private final Label saveStatus = Ui.status("No changes pending.");
    private final Label harnessError = Ui.status("");
    private final Button saveButton = Ui.button("Save harness settings", "primary-button",
        new SaveHarnessHandler());
    private final PermissionsSection permissionsSection;
    private final TextField updateUrlField = new TextField();
    private final Label updateUrlStatus = Ui.status("No update manifest URL is configured.");
    private final Label updateVersionLabel = Ui.muted("");
    private final Label updateResult = Ui.status("No update check has run.");
    private final Button saveUpdateUrlButton = Ui.button("Save update URL", "primary-button",
        new SaveUpdateUrlHandler());
    private final Button checkUpdatesButton = Ui.button("Check now", "secondary-button",
        new CheckUpdatesHandler());
    // A bounded queue keeps repeated saves from accumulating database writes.
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("settings"), new ThreadPoolExecutor.AbortPolicy());
    // A separate pool so a slow manifest check never blocks a settings save.
    private final ThreadPoolExecutor updateBackground = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(2),
        new UiThreadFactory("updates"), new ThreadPoolExecutor.AbortPolicy());

    public SettingsView(AppState stateValue) {
        this.state = stateValue;
        this.permissionsSection = new PermissionsSection(stateValue);
        ThemeManager.bind(lightTheme, state);
        ThemeManager.bindSystemFollow(systemTheme, state);
        fallback.setSelected(state.getProviders().isFallbackEnabled());
        fallback.setOnAction(new FallbackHandler());
        codexField.getStyleClass().add("text-field");
        openCodeField.getStyleClass().add("text-field");
        claudeField.getStyleClass().add("text-field");
        acpField.getStyleClass().add("text-field");
        codexField.setPromptText("Path to the Codex executable");
        openCodeField.setPromptText("OpenCode server URL");
        claudeField.setPromptText("Path to the Claude Code executable");
        acpField.setPromptText("Path to the ACP executable");
        updateUrlField.getStyleClass().add("text-field");
        updateUrlField.setPromptText("https://example.com/update-manifest.txt");
        updateVersionLabel.setText("Current version: "
            + state.getUpdates().getCurrentVersion());
        FocusSupport.install(saveButton, "Save harness settings");
        FocusSupport.install(checkUpdatesButton, "Check for updates");
        submit(new LoadHarnessTask());
        submit(new LoadUpdateUrlTask());
    }

    public Parent root() {
        root.getStyleClass().add("page");
        root.setFitToWidth(true);

        VBox inner = new VBox();
        inner.getStyleClass().add("page-inner");
        inner.getChildren().add(new PageHeader("Settings",
            "Set preferences, configure optional harnesses, and review local data storage.", null));
        inner.getChildren().add(new SectionCard("Appearance",
            "Choose the workspace theme. The change applies immediately.", appearance()));
        inner.getChildren().add(new SectionCard("Model routing",
            "Control whether unavailable models may be replaced by discovered alternatives.",
            routing()));
        inner.getChildren().add(new SectionCard("Permissions",
            "Review the active rules, add or remove your own, and inspect recent decisions.",
            permissionsSection.node()));
        inner.getChildren().add(new SectionCard("Optional harnesses",
            "Paths and URLs are stored locally. Restart to register any change.", harnesses()));
        inner.getChildren().add(new SectionCard("Updates",
            "Checks the configured release manifest. Nothing is downloaded or installed "
            + "automatically.", updates()));
        inner.getChildren().add(new SectionCard("Data and privacy",
            "No mandatory cloud backend and no telemetry.", privacy()));
        inner.getChildren().add(com.tetherolide.ui.accessibility.KeyboardGuide.build());

        root.setContent(inner);
        return root;
    }

    private VBox appearance() {
        VBox box = new VBox(8);
        box.getChildren().add(lightTheme);
        box.getChildren().add(systemTheme);
        box.getChildren().add(Ui.muted(
            "Following the system theme re-resolves at startup; an explicit choice overrides it."));
        return box;
    }

    private VBox routing() {
        VBox box = new VBox(8);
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
        grid.add(new HBox(8, saveButton, saveStatus), 1, 4);
        grid.add(harnessError, 1, 5);
        grid.add(Ui.muted("Harness changes are read at startup; restart to register them."),
            1, 6);
        return grid;
    }

    private VBox updates() {
        VBox box = new VBox(8);
        HBox urlRow = new HBox(8, updateUrlField, saveUpdateUrlButton);
        HBox.setHgrow(updateUrlField, Priority.ALWAYS);
        box.getChildren().add(new Label("Manifest URL"));
        box.getChildren().add(urlRow);
        box.getChildren().add(updateUrlStatus);
        box.getChildren().add(updateVersionLabel);
        HBox checkRow = new HBox(8, checkUpdatesButton, updateResult);
        HBox.setHgrow(updateResult, Priority.ALWAYS);
        box.getChildren().add(checkRow);
        box.getChildren().add(Ui.muted(
            "A check reads only the manifest. If a newer release is listed, download and "
            + "install it yourself from the published link."));
        return box;
    }

    /** Manifest URL rules shared with the update service; blank clears the setting. */
    static String validateUpdateUrl(String value) {
        return UpdateService.validateManifestUrl(value);
    }

    /** Returns the first validation problem, or null when every harness value is usable. */
    static String validateHarness(String codex, String openCode, String claude, String acp) {        if (validateUrl(openCode) != null) {
            return "OpenCode URL " + validateUrl(openCode);
        }
        if (validateExecutable(codex) != null) {
            return "Codex executable " + validateExecutable(codex);
        }
        if (validateExecutable(claude) != null) {
            return "Claude Code executable " + validateExecutable(claude);
        }
        if (validateExecutable(acp) != null) {
            return "ACP executable " + validateExecutable(acp);
        }
        return null;
    }

    static String validateUrl(String value) {
        if (value == null || value.trim().length() == 0) {
            return null;
        }
        String trimmed = value.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return "must start with http:// or https://";
        }
        if (trimmed.indexOf(' ') >= 0) {
            return "must not contain spaces";
        }
        return null;
    }

    static String validateExecutable(String value) {
        if (value == null || value.trim().length() == 0) {
            return null;
        }
        String trimmed = value.trim();
        if (!new File(trimmed).exists()) {
            return "does not exist: " + trimmed;
        }
        return null;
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

    private boolean submit(Runnable task) {
        try {
            background.execute(task);
            return true;
        } catch (RejectedExecutionException error) {
            Ui.setStatusError(saveStatus, "Too many pending tasks; try again shortly.");
            return false;
        }
    }

    private class FallbackHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            state.getProviders().setFallbackEnabled(fallback.isSelected());
        }
    }

    private class SaveHarnessHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String codex = codexField.getText();
            String openCode = openCodeField.getText();
            String claude = claudeField.getText();
            String acp = acpField.getText();
            String problem = validateHarness(codex, openCode, claude, acp);
            if (problem != null) {
                markField(codexField, validateExecutable(codex) != null);
                markField(openCodeField, validateUrl(openCode) != null);
                markField(claudeField, validateExecutable(claude) != null);
                markField(acpField, validateExecutable(acp) != null);
                Ui.setStatusError(harnessError, problem);
                Ui.setStatusError(saveStatus, "Fix the highlighted harness values.");
                return;
            }
            markField(codexField, false);
            markField(openCodeField, false);
            markField(claudeField, false);
            markField(acpField, false);
            harnessError.setText("");
            saveButton.setDisable(true);
            Ui.setStatus(saveStatus, "Saving...");
            if (!submit(new SaveHarnessTask(codex, openCode, claude, acp))) {
                saveButton.setDisable(false);
            }
        }
    }

    private void markField(TextField field, boolean invalid) {
        if (invalid) {
            if (!field.getStyleClass().contains("field-error")) {
                field.getStyleClass().add("field-error");
            }
        } else {
            field.getStyleClass().remove("field-error");
        }
    }

    // SettingRepository reads and writes a database row, so it stays off the JavaFX thread.
    private class LoadHarnessTask implements Runnable {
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

    private class HarnessLoaded implements Runnable {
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

    private class SaveHarnessTask implements Runnable {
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

    private class HarnessSaved implements Runnable {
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

    private class HarnessFailed implements Runnable {
        private final String error;

        HarnessFailed(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            Ui.setStatusError(saveStatus, this.error);
        }
    }

    private class SaveUpdateUrlHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String value = updateUrlField.getText().trim();
            String problem = validateUpdateUrl(value);
            if (problem != null) {
                markField(updateUrlField, true);
                Ui.setStatusError(updateUrlStatus, "Update manifest URL " + problem + ".");
                return;
            }
            markField(updateUrlField, false);
            saveUpdateUrlButton.setDisable(true);
            Ui.setStatus(updateUrlStatus, "Saving...");
            if (!submit(new SaveUpdateUrlTask(value))) {
                saveUpdateUrlButton.setDisable(false);
            }
        }
    }

    private class CheckUpdatesHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            checkUpdatesButton.setDisable(true);
            Ui.setStatus(updateResult, "Checking the release manifest...");
            try {
                updateBackground.execute(new CheckUpdatesTask());
            } catch (RejectedExecutionException error) {
                checkUpdatesButton.setDisable(false);
                Ui.setStatusError(updateResult,
                    "A check is already pending; try again shortly.");
            }
        }
    }

    // SettingRepository reads and writes a database row, so it stays off the JavaFX thread.
    private class LoadUpdateUrlTask implements Runnable {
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

    private class UpdateUrlLoaded implements Runnable {
        private final String url;
        private final String error;

        UpdateUrlLoaded(String urlValue, String errorValue) {
            this.url = urlValue;
            this.error = errorValue;
        }

        public void run() {
            updateUrlField.setText(this.url);
            if (this.error != null) {
                Ui.setStatusError(updateUrlStatus, this.error);
            } else if (this.url.length() == 0) {
                Ui.setStatus(updateUrlStatus, "No update manifest URL is configured.");
            } else {
                Ui.setStatus(updateUrlStatus, "Configured URL: " + this.url);
            }
        }
    }

    private class SaveUpdateUrlTask implements Runnable {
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

    private class UpdateUrlSaved implements Runnable {
        private final String url;
        private final String error;

        UpdateUrlSaved(String urlValue, String errorValue) {
            this.url = urlValue;
            this.error = errorValue;
        }

        public void run() {
            saveUpdateUrlButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(updateUrlStatus, "Could not save: " + this.error);
            } else if (this.url.length() == 0) {
                Ui.setStatusSuccess(updateUrlStatus,
                    "Cleared. Update checks are now disabled.");
            } else {
                Ui.setStatusSuccess(updateUrlStatus, "Configured URL: " + this.url);
            }
        }
    }

    // The network call and manifest parsing run here, never on the JavaFX thread.
    private class CheckUpdatesTask implements Runnable {
        public void run() {
            UpdateCheckResult result;
            try {
                result = state.getUpdates().check();
            } catch (RuntimeException error) {
                result = UpdateCheckResult.unavailable(
                    state.getUpdates().getCurrentVersion(),
                    "Update check failed: " + error.getMessage());
            }
            Platform.runLater(new UpdateCheckFinished(result));
        }
    }

    private class UpdateCheckFinished implements Runnable {
        private final UpdateCheckResult result;

        UpdateCheckFinished(UpdateCheckResult resultValue) {
            this.result = resultValue;
        }

        public void run() {
            checkUpdatesButton.setDisable(false);
            UpdateCheckResult.Status status = this.result.getStatus();
            if (status == UpdateCheckResult.Status.AVAILABLE
                    || status == UpdateCheckResult.Status.UP_TO_DATE) {
                Ui.setStatusSuccess(updateResult, this.result.getMessage());
            } else if (status == UpdateCheckResult.Status.UNAVAILABLE) {
                Ui.setStatusError(updateResult, this.result.getMessage());
            } else {
                Ui.setStatus(updateResult, this.result.getMessage());
            }
        }
    }
}
