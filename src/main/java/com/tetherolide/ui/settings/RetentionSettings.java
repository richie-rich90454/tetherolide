package com.tetherolide.ui.settings;

import com.tetherolide.app.AppState;
import com.tetherolide.storage.RetentionService;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.stage.Window;

/** Retention age and pinned-item choice with a counted dry run before any delete. */
final class RetentionSettings {

    private static final String[] RETENTION_LABELS = {"30 days", "90 days", "365 days",
        "Never"};
    private static final int[] RETENTION_DAYS = {30, 90, 365, 0};

    private enum RetentionMode {
        COUNT, APPLY
    }

    private final AppState state;
    private final SettingsTaskQueue queue;
    private final RetentionService retention;
    private final ComboBox<String> ageBox = new ComboBox<String>();
    private final CheckBox pinnedBox = new CheckBox();
    private final Label status = Ui.status("Retention has not run yet.");
    private final Button dryRunButton = Ui.button("Dry run", "subtle-button",
        new DryRunRetentionHandler());
    private final Button applyButton = Ui.button("Apply retention", "danger-button",
        new ApplyRetentionHandler());
    private final UiProgress uiProgress = new UiProgress();

    RetentionSettings(AppState stateValue, SettingsTaskQueue queueValue) {
        this.state = stateValue;
        this.queue = queueValue;
        this.retention = new RetentionService(stateValue.getDatabase(),
            stateValue.getSettings(), stateValue.getDataDirectory());
        status.setAccessibleRole(AccessibleRole.TEXT);
        for (int index = 0; index < RETENTION_LABELS.length; index++) {
            ageBox.getItems().add(RETENTION_LABELS[index]);
        }
        ageBox.setValue(RETENTION_LABELS[RETENTION_LABELS.length - 1]);
        queue.submit(new LoadRetentionTask(), status);
    }

    ComboBox<String> ageBox() {
        return ageBox;
    }

    CheckBox pinnedBox() {
        return pinnedBox;
    }

    Label status() {
        return status;
    }

    Button dryRunButton() {
        return dryRunButton;
    }

    Button applyButton() {
        return applyButton;
    }

    private int selectedDays() {
        int index = ageBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= RETENTION_DAYS.length) {
            return 0;
        }
        return RETENTION_DAYS[index];
    }

    private static String labelForDays(int days) {
        for (int index = 0; index < RETENTION_DAYS.length; index++) {
            if (RETENTION_DAYS[index] == days) {
                return RETENTION_LABELS[index];
            }
        }
        return RETENTION_LABELS[RETENTION_LABELS.length - 1];
    }

    private void start(RetentionMode mode, RetentionResultHandler next) {
        int ageDays = selectedDays();
        boolean pinned = pinnedBox.isSelected();
        dryRunButton.setDisable(true);
        applyButton.setDisable(true);
        Ui.setStatus(status, mode == RetentionMode.COUNT
            ? "Counting what would be deleted..." : "Deleting...");
        if (!queue.submit(new RetentionTask(mode, ageDays, pinned, next), status)) {
            dryRunButton.setDisable(false);
            applyButton.setDisable(false);
        }
    }

    private Window ownerWindow() {
        if (ageBox.getScene() == null) {
            // why: a dialog opened before the view joins a scene has no owner to attach to.
            return null;
        }
        return ageBox.getScene().getWindow();
    }

    private interface RetentionResultHandler {
        void onFinished(RetentionService.Report report, String error);
    }

    private final class DryRunRetentionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            start(RetentionMode.COUNT, new RetentionFinished("Dry run"));
        }
    }

    private final class ApplyRetentionHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            start(RetentionMode.COUNT, new ConfirmRetention());
        }
    }

    private final class RetentionTask implements Runnable {
        private final RetentionMode mode;
        private final int ageDays;
        private final boolean pinned;
        private final RetentionResultHandler next;

        RetentionTask(RetentionMode modeValue, int ageDaysValue, boolean pinnedValue,
                      RetentionResultHandler nextHandler) {
            this.mode = modeValue;
            this.ageDays = ageDaysValue;
            this.pinned = pinnedValue;
            this.next = nextHandler;
        }

        public void run() {
            RetentionService.Report report = null;
            String error = null;
            try {
                if (this.mode == RetentionMode.APPLY) {
                    retention.saveSettings(this.ageDays, this.pinned);
                    report = retention.apply(this.ageDays, this.pinned,
                        RetentionService.DEFAULT_CAP, uiProgress);
                } else {
                    report = retention.dryRun(this.ageDays, this.pinned,
                        RetentionService.DEFAULT_CAP, uiProgress);
                }
            } catch (RuntimeException failure) {
                error = failure.getMessage();
            }
            Platform.runLater(new RetentionDelivery(this.next, report, error));
        }
    }

    private final class RetentionDelivery implements Runnable {
        private final RetentionResultHandler next;
        private final RetentionService.Report report;
        private final String error;

        RetentionDelivery(RetentionResultHandler nextHandler,
                          RetentionService.Report reportValue, String errorValue) {
            this.next = nextHandler;
            this.report = reportValue;
            this.error = errorValue;
        }

        public void run() {
            dryRunButton.setDisable(false);
            applyButton.setDisable(false);
            this.next.onFinished(this.report, this.error);
        }
    }

    private final class RetentionFinished implements RetentionResultHandler {
        private final String label;

        RetentionFinished(String labelValue) {
            this.label = labelValue;
        }

        public void onFinished(RetentionService.Report report, String error) {
            if (error != null) {
                Ui.setStatusError(status, this.label + " failed: " + error);
            } else if (report.isDryRun()) {
                Ui.setStatus(status, report.describe());
            } else {
                Ui.setStatusSuccess(status, report.describe());
            }
        }
    }

    private final class ConfirmRetention implements RetentionResultHandler {
        public void onFinished(RetentionService.Report report, String error) {
            if (error != null) {
                Ui.setStatusError(status, "Counting failed: " + error);
                return;
            }
            if (report.totalDatabaseRows() == 0 && report.getCrashReports() == 0
                    && report.getBackups() == 0) {
                Ui.setStatus(status, report.describe());
                return;
            }
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("Delete old local data?");
            alert.setHeaderText("This cannot be undone.");
            alert.setContentText(report.describe() + "\n\nDelete this data now?");
            alert.initOwner(ownerWindow());
            ThemeManager.install(alert, state);
            ButtonType answer = alert.showAndWait().orElse(ButtonType.CANCEL);
            if (answer == ButtonType.OK) {
                start(RetentionMode.APPLY, new RetentionFinished("Apply retention"));
            } else {
                Ui.setStatus(status, "Nothing was deleted.");
            }
        }
    }

    private final class LoadRetentionTask implements Runnable {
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

    private final class RetentionSettingsLoaded implements Runnable {
        private final int ageDays;
        private final boolean pinned;

        RetentionSettingsLoaded(int ageDaysValue, boolean pinnedValue) {
            this.ageDays = ageDaysValue;
            this.pinned = pinnedValue;
        }

        public void run() {
            ageBox.setValue(labelForDays(this.ageDays));
            pinnedBox.setSelected(this.pinned);
        }
    }

    private final class RetentionLoadFailed implements Runnable {
        private final String error;

        RetentionLoadFailed(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            Ui.setStatusError(status, "Could not load retention settings: " + this.error);
        }
    }

    private final class UiProgress implements RetentionService.Progress {
        public void update(String phase, int completed, int total) {
            Platform.runLater(new ProgressUpdate(phase, completed, total));
        }
    }

    private final class ProgressUpdate implements Runnable {
        private final String phase;
        private final int completed;
        private final int total;

        ProgressUpdate(String phaseValue, int completedValue, int totalValue) {
            this.phase = phaseValue;
            this.completed = completedValue;
            this.total = totalValue;
        }

        public void run() {
            Ui.setStatus(status, this.phase + ": " + this.completed + " of " + this.total);
        }
    }
}
