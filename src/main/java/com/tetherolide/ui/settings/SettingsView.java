package com.tetherolide.ui.settings;

import com.tetherolide.app.AppState;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import com.tetherolide.ui.permissions.PermissionsSection;
import com.tetherolide.ui.theme.ThemeManager;
import com.tetherolide.storage.RetentionService;
import com.tetherolide.update.UpdateCheckResult;
import com.tetherolide.update.UpdateService;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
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
    private static final String[] RETENTION_LABELS = {"30 days", "90 days", "365 days", "Never"};
    private static final int[] RETENTION_DAYS = {30, 90, 365, 0};

    private final ScrollPane root = new ScrollPane();
    private final AppState state;
    private final CheckBox lightTheme = new CheckBox("Use light theme");
    private final CheckBox systemTheme = new CheckBox("Follow the operating system theme");
    private final CheckBox fallback = new CheckBox("Allow transparent model fallback");
    private final TextField codexField = new TextField();
    private final TextField openCodeField = new TextField();
    private final TextField claudeField = new TextField();
    private final TextField acpField = new TextField();
    private final TextField tokenizerPathField = new TextField();
    private final TextField tokenizerFamilyField = new TextField();
    private final Label tokenizerStatus = Ui.status("No local tokenizer configured.");
    private final Button saveTokenizerButton = Ui.button("Save tokenizer settings",
        "secondary-button", new SaveTokenizerHandler());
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
    private final ComboBox<String> retentionAge = new ComboBox<String>();
    private final CheckBox retentionPinned =
        new CheckBox("Also delete pinned conversations");
    private final Label retentionStatus = Ui.status("Retention has not run yet.");
    private final Button retentionDryRunButton = Ui.button("Dry run", "secondary-button",
        new DryRunRetentionHandler());
    private final Button retentionApplyButton = Ui.button("Apply retention", "primary-button",
        new ApplyRetentionHandler());
    private final UiProgress uiProgress = new UiProgress();
    private final RetentionService retention;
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
        this.retention = new RetentionService(stateValue.getDatabase(),
            stateValue.getSettings(), stateValue.getDataDirectory());
        for (int index = 0; index < RETENTION_LABELS.length; index++) {
            this.retentionAge.getItems().add(RETENTION_LABELS[index]);
        }
        this.retentionAge.setValue(RETENTION_LABELS[RETENTION_LABELS.length - 1]);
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
        tokenizerPathField.getStyleClass().add("text-field");
        tokenizerFamilyField.getStyleClass().add("text-field");
        tokenizerPathField.setPromptText("Path to tokenizer.json (optional)");
        tokenizerFamilyField.setPromptText("Model family key (optional; empty means all)");
        tokenizerPathField.setText(state.getSettings().get("tokenizer.local.path", ""));
        tokenizerFamilyField.setText(state.getSettings().get("tokenizer.local.family", ""));
        updateUrlField.getStyleClass().add("text-field");
        updateUrlField.setPromptText("https://example.com/update-manifest.txt");
        updateVersionLabel.setText("Current version: "
            + state.getUpdates().getCurrentVersion());
        FocusSupport.install(saveButton, "Save harness settings");
        FocusSupport.install(checkUpdatesButton, "Check for updates");
        submit(new LoadHarnessTask());
        submit(new LoadUpdateUrlTask());
        submit(new LoadRetentionTask());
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
        inner.getChildren().add(new SectionCard("Tokenization",
            "An optional local tokenizer.json makes token counts exact for its model family.",
            tokenizer()));
        inner.getChildren().add(new SectionCard("Updates",
            "Checks the configured release manifest. Nothing is downloaded or installed "
            + "automatically.", updates()));
        inner.getChildren().add(new SectionCard("Data retention",
            "Delete old local conversations, agent history, crash reports and backups. "
            + "Nothing is deleted until you confirm the exact count.", retention()));
        inner.getChildren().add(new SectionCard("Data and privacy",
            "No mandatory cloud backend and no telemetry.", privacy()));
        inner.getChildren().add(com.tetherolide.ui.accessibility.KeyboardGuide.build());

        root.setContent(inner);
        return root;
    }

    /** Field caption that is programmatically tied to its control. */
    static Label fieldLabel(String text, Node control) {
        Label label = new Label(text);
        label.setLabelFor(control);
        return label;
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
        grid.add(fieldLabel("Codex executable", codexField), 0, 0);
        grid.add(codexField, 1, 0);
        grid.add(fieldLabel("OpenCode URL", openCodeField), 0, 1);
        grid.add(openCodeField, 1, 1);
        grid.add(fieldLabel("Claude Code executable", claudeField), 0, 2);
        grid.add(claudeField, 1, 2);
        grid.add(fieldLabel("ACP executable", acpField), 0, 3);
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
        box.getChildren().add(fieldLabel("Manifest URL", updateUrlField));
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

    private VBox retention() {
        VBox box = new VBox(8);
        HBox ageRow = new HBox(8, fieldLabel("Delete data older than", retentionAge),
            retentionAge);
        box.getChildren().add(ageRow);
        box.getChildren().add(retentionPinned);
        HBox buttonRow = new HBox(8, retentionDryRunButton, retentionApplyButton,
            retentionStatus);
        HBox.setHgrow(retentionStatus, Priority.ALWAYS);
        box.getChildren().add(buttonRow);
        box.getChildren().add(Ui.muted(
            "Pinned conversations are kept unless you include them. Active agent runs and "
            + "the newest backup are never deleted. Apply first counts, then asks for "
            + "confirmation."));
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
        // why: the harness settings are valid.
        return null;
    }

    static String validateUrl(String value) {
        if (value == null || value.trim().length() == 0) {
            // why: an empty URL is allowed.
            return null;
        }
        String trimmed = value.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return "must start with http:// or https://";
        }
        if (trimmed.indexOf(' ') >= 0) {
            return "must not contain spaces";
        }
        // why: the URL is valid.
        return null;
    }

    static String validateExecutable(String value) {
        if (value == null || value.trim().length() == 0) {
            // why: an empty executable is allowed.
            return null;
        }
        String trimmed = value.trim();
        if (!new File(trimmed).exists()) {
            return "does not exist: " + trimmed;
        }
        // why: the executable exists.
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

    private interface RetentionResultHandler {
        void onFinished(RetentionService.Report report, String error);
    }

    private int selectedRetentionDays() {
        int index = retentionAge.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= RETENTION_DAYS.length) {
            return 0;
        }
        return RETENTION_DAYS[index];
    }

    private static String labelForRetentionDays(int days) {
        for (int index = 0; index < RETENTION_DAYS.length; index++) {
            if (RETENTION_DAYS[index] == days) {
                return RETENTION_LABELS[index];
            }
        }
        return RETENTION_LABELS[RETENTION_LABELS.length - 1];
    }

    private void startRetention(boolean dryRunValue, RetentionResultHandler next) {
        int ageDays = selectedRetentionDays();
        boolean pinned = retentionPinned.isSelected();
        retentionDryRunButton.setDisable(true);
        retentionApplyButton.setDisable(true);
        Ui.setStatus(retentionStatus,
            dryRunValue ? "Counting what would be deleted..." : "Deleting...");
        if (!submit(new RetentionTask(dryRunValue, ageDays, pinned, next))) {
            retentionDryRunButton.setDisable(false);
            retentionApplyButton.setDisable(false);
        }
    }

    private class DryRunRetentionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            startRetention(true, new RetentionFinished("Dry run"));
        }
    }

    private class ApplyRetentionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            startRetention(true, new ConfirmRetention());
        }
    }

    private class RetentionTask implements Runnable {
        private final boolean dryRunValue;
        private final int ageDays;
        private final boolean pinned;
        private final RetentionResultHandler next;

        RetentionTask(boolean dryRun, int ageDaysValue, boolean includePinnedValue,
                      RetentionResultHandler nextHandler) {
            this.dryRunValue = dryRun;
            this.ageDays = ageDaysValue;
            this.pinned = includePinnedValue;
            this.next = nextHandler;
        }

        public void run() {
            RetentionService.Report report = null;
            String error = null;
            try {
                if (!this.dryRunValue) {
                    retention.saveSettings(this.ageDays, this.pinned);
                }
                if (this.dryRunValue) {
                    report = retention.dryRun(this.ageDays, this.pinned,
                        RetentionService.DEFAULT_CAP, uiProgress);
                } else {
                    report = retention.apply(this.ageDays, this.pinned,
                        RetentionService.DEFAULT_CAP, uiProgress);
                }
            } catch (RuntimeException failure) {
                error = failure.getMessage();
            }
            Platform.runLater(new RetentionDelivery(this.next, report, error));
        }
    }

    private class RetentionDelivery implements Runnable {
        private final RetentionResultHandler next;
        private final RetentionService.Report report;
        private final String error;

        RetentionDelivery(RetentionResultHandler nextHandler, RetentionService.Report reportValue,
                          String errorValue) {
            this.next = nextHandler;
            this.report = reportValue;
            this.error = errorValue;
        }

        public void run() {
            retentionDryRunButton.setDisable(false);
            retentionApplyButton.setDisable(false);
            this.next.onFinished(this.report, this.error);
        }
    }

    private class RetentionFinished implements RetentionResultHandler {
        private final String label;

        RetentionFinished(String labelValue) {
            this.label = labelValue;
        }

        public void onFinished(RetentionService.Report report, String error) {
            if (error != null) {
                Ui.setStatusError(retentionStatus, this.label + " failed: " + error);
            } else if (report.isDryRun()) {
                Ui.setStatus(retentionStatus, report.describe());
            } else {
                Ui.setStatusSuccess(retentionStatus, report.describe());
            }
        }
    }

    private class ConfirmRetention implements RetentionResultHandler {
        public void onFinished(RetentionService.Report report, String error) {
            if (error != null) {
                Ui.setStatusError(retentionStatus, "Counting failed: " + error);
                return;
            }
            if (report.totalDatabaseRows() == 0 && report.getCrashReports() == 0
                    && report.getBackups() == 0) {
                Ui.setStatus(retentionStatus, report.describe());
                return;
            }
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("Delete old local data?");
            alert.setHeaderText("This cannot be undone.");
            alert.setContentText(report.describe() + "\n\nDelete this data now?");
            ButtonType answer = alert.showAndWait().orElse(ButtonType.CANCEL);
            if (answer == ButtonType.OK) {
                startRetention(false, new RetentionFinished("Apply retention"));
            } else {
                Ui.setStatus(retentionStatus, "Nothing was deleted.");
            }
        }
    }

    private class LoadRetentionTask implements Runnable {
        public void run() {
            try {
                int age = retention.ageDays();
                boolean pinned = retention.includePinned();
                Platform.runLater(new RetentionSettingsLoaded(age, pinned));
            } catch (RuntimeException error) {
                Platform.runLater(new RetentionLoadFailed(error.getMessage()));
            }
        }
    }

    private class RetentionSettingsLoaded implements Runnable {
        private final int ageDays;
        private final boolean pinned;

        RetentionSettingsLoaded(int ageDaysValue, boolean pinnedValue) {
            this.ageDays = ageDaysValue;
            this.pinned = pinnedValue;
        }

        public void run() {
            retentionAge.setValue(labelForRetentionDays(this.ageDays));
            retentionPinned.setSelected(this.pinned);
        }
    }

    private class RetentionLoadFailed implements Runnable {
        private final String error;

        RetentionLoadFailed(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            Ui.setStatusError(retentionStatus,
                "Could not load retention settings: " + this.error);
        }
    }

    private class UiProgress implements RetentionService.Progress {
        public void update(String phase, int completed, int total) {
            Platform.runLater(new ProgressUpdate(phase, completed, total));
        }
    }

    private VBox tokenizer() {
        VBox box = new VBox(8);
        box.getChildren().add(fieldLabel("Local tokenizer.json path", tokenizerPathField));
        box.getChildren().add(tokenizerPathField);
        box.getChildren().add(fieldLabel("Model family key", tokenizerFamilyField));
        box.getChildren().add(tokenizerFamilyField);
        box.getChildren().add(new HBox(8, saveTokenizerButton, tokenizerStatus));
        box.getChildren().add(Ui.muted("Counts are exact only when the file's normalizer and "
            + "pre-tokenizer are fully supported; otherwise they stay marked as estimates."));
        return box;
    }

    private class SaveTokenizerHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            String path = tokenizerPathField.getText() == null
                ? "" : tokenizerPathField.getText().trim();
            String family = tokenizerFamilyField.getText() == null
                ? "" : tokenizerFamilyField.getText().trim();
            saveTokenizerButton.setDisable(true);
            Ui.setStatus(tokenizerStatus, "Saving tokenizer settings...");
            if (!submit(new SaveTokenizerTask(path, family))) {
                saveTokenizerButton.setDisable(false);
            }
        }
    }

    private class SaveTokenizerTask implements Runnable {

        private final String path;
        private final String family;

        SaveTokenizerTask(String pathValue, String familyValue) {
            this.path = pathValue;
            this.family = familyValue;
        }

        public void run() {
            try {
                state.getSettings().put("tokenizer.local.path", this.path);
                state.getSettings().put("tokenizer.local.family", this.family);
                Platform.runLater(new TokenizerSaved(
                    "Saved. Restart to load the tokenizer.", null));
            } catch (RuntimeException error) {
                Platform.runLater(new TokenizerSaved(null, error.getMessage()));
            }
        }
    }

    private class TokenizerSaved implements Runnable {

        private final String message;
        private final String error;

        TokenizerSaved(String messageValue, String errorValue) {
            this.message = messageValue;
            this.error = errorValue;
        }

        public void run() {
            saveTokenizerButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(tokenizerStatus, "Could not save: " + this.error);
            } else {
                Ui.setStatusSuccess(tokenizerStatus, this.message);
            }
        }
    }

    private class ProgressUpdate implements Runnable {
        private final String phase;
        private final int completed;
        private final int total;

        ProgressUpdate(String phaseValue, int completedValue, int totalValue) {
            this.phase = phaseValue;
            this.completed = completedValue;
            this.total = totalValue;
        }

        public void run() {
            Ui.setStatus(retentionStatus,
                this.phase + ": " + this.completed + " of " + this.total);
        }
    }
}
