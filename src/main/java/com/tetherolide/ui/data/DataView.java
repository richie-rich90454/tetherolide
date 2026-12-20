package com.tetherolide.ui.data;

import com.tetherolide.app.AppState;
import com.tetherolide.storage.AttachmentStore;
import com.tetherolide.storage.BackupScheduler;
import com.tetherolide.storage.BackupService;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.scene.AccessibleRole;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.io.File;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Local backup, verification and restore controls with confirmation-gated changes. */
public class DataView {

    private static final String CONFIRM_WORD = "RESTORE";

    private final AppState state;
    private final BackupService backups;
    private final BackupScheduler backupScheduler;
    private final ScrollPane root = new ScrollPane();
    // A bounded queue keeps repeated clicks from accumulating backup work.
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("data"), new ThreadPoolExecutor.AbortPolicy());

    private final TextField destinationField = new TextField();
    private final TextField verifyPathField = new TextField();
    private final TextField restoreTargetField = new TextField();
    private final TextField confirmField = new TextField();
    private final Label backupStatus = Ui.status("Choose a destination to begin.");
    private final Label verifyStatus = Ui.status("Choose a backup folder to check its hashes.");
    private final Label restoreStatus = Ui.status("Verify a backup, then type RESTORE.");
    private final Label cleanupStatus = Ui.status("No cleanup has been run.");
    private final Label lastBackupValue = new Label("None yet");
    private final VBox backupResult = new VBox(8);
    private final TextField intervalField = new TextField();
    private final Label scheduleStatus = Ui.status("Automatic backups are off.");
    private final Label scheduledLastBackup = new Label("Never");
    private final Label scheduledLastResult = new Label("No automatic backup has run.");

    private final Button chooseDestinationButton = Ui.button(
        "Choose destination", "ghost-button", new ChooseDestinationHandler());
    private final Button createBackupButton = Ui.button(
        "Create backup", "primary-button", new CreateBackupHandler());
    private final Button chooseBackupButton = Ui.button(
        "Choose backup", "subtle-button", new ChooseBackupHandler());
    private final Button verifyButton = Ui.button(
        "Verify backup", "primary-button", new VerifyBackupHandler());
    private final Button chooseRestoreTargetButton = Ui.button(
        "Choose target folder", "subtle-button", new ChooseRestoreTargetHandler());
    private final Button restoreButton = Ui.button(
        "Restore", "danger-button", new RestoreHandler());
    private final Button cleanupButton = Ui.button(
        "Cleanup unreferenced attachments", "subtle-button", new CleanupHandler());
    private final Button saveIntervalButton = Ui.button(
        "Save interval", "subtle-button", new SaveIntervalHandler());

    private volatile Path destinationDirectory;
    private volatile Path verifyDirectory;
    private volatile Path restoreTargetDirectory;
    private volatile boolean restoreRunning;

    public DataView(AppState stateValue) {
        this.state = stateValue;
        this.backups = stateValue.getBackups();
        this.backupScheduler = stateValue.getBackupScheduler();
        this.destinationField.setEditable(false);
        this.destinationField.setPromptText("Choose a backup destination");
        this.destinationField.getStyleClass().add("text-field");
        this.verifyPathField.setEditable(false);
        this.verifyPathField.setPromptText("Choose a backup to verify");
        this.verifyPathField.getStyleClass().add("text-field");
        this.restoreTargetField.setEditable(false);
        this.restoreTargetField.setPromptText("Choose a separate restore target");
        this.restoreTargetField.getStyleClass().add("text-field");
        this.confirmField.setPromptText("Type RESTORE to confirm");
        this.confirmField.getStyleClass().add("text-field");
        this.confirmField.textProperty().addListener(new ConfirmationListener());
        this.destinationField.setAccessibleText("Backup destination folder");
        this.verifyPathField.setAccessibleText("Backup folder to verify");
        this.restoreTargetField.setAccessibleText("Restore target folder");
        this.confirmField.setAccessibleText("Restore confirmation word");
        this.intervalField.setAccessibleText("Automatic backup interval in hours");
        this.backupStatus.setAccessibleRole(AccessibleRole.TEXT);
        this.verifyStatus.setAccessibleRole(AccessibleRole.TEXT);
        this.restoreStatus.setAccessibleRole(AccessibleRole.TEXT);
        this.cleanupStatus.setAccessibleRole(AccessibleRole.TEXT);
        this.scheduleStatus.setAccessibleRole(AccessibleRole.TEXT);
        this.restoreButton.setDisable(true);
        FocusSupport.install(chooseDestinationButton, "Choose the backup destination folder");
        FocusSupport.install(chooseBackupButton, "Choose a backup manifest to verify");
        FocusSupport.install(chooseRestoreTargetButton, "Choose the restore target folder");
        FocusSupport.install(createBackupButton, "Create a consistent backup");
        FocusSupport.install(verifyButton, "Verify backup hashes");
        FocusSupport.install(restoreButton, "Restore into the chosen target folder");
        FocusSupport.install(cleanupButton, "Clean up unreferenced attachments");
        FocusSupport.install(saveIntervalButton, "Save the automatic backup interval");
        this.backupResult.getChildren().add(new EmptyState("folder", "No backup yet",
            "Choose a destination, then create the first consistent backup."));
        this.intervalField.getStyleClass().add("text-field");
        this.intervalField.setPromptText("Hours between automatic backups; 0 turns them off");
        this.intervalField.setText(formatHours(this.backupScheduler.getIntervalHours()));
        this.refreshScheduleLabels();
    }

    public Parent root() {
        root.getStyleClass().add("page");
        root.setFitToWidth(true);

        VBox inner = new VBox(18);
        inner.getStyleClass().add("page-inner");
        inner.setMaxWidth(1100);
        inner.setPadding(new Insets(24));
        inner.getChildren().add(new PageHeader("Data",
            "Backups, verification, restore and portable data",
            new HBox(8, Ui.chip("Local only"))));
        inner.getChildren().add(new SectionCard("Consistent backup",
            "Backups are created with the database engine, not by copying files.",
            backupContent()));
        inner.getChildren().add(new SectionCard("Verify a backup",
            "Check the recorded hashes before you rely on a backup.", verifyContent()));
        inner.getChildren().add(new SectionCard("Automatic backup",
            "Runs on a timer in the background. Off by default.",
            scheduleContent()));
        inner.getChildren().add(new SectionCard("Backup rotation",
            "Old backups are pruned automatically.", rotationContent()));
        inner.getChildren().add(new SectionCard("Attachment manifest",
            "One hash list covers the database export and every attachment.",
            manifestContent()));
        inner.getChildren().add(new SectionCard("Import and export",
            "Move conversations and whole data directories deliberately.", importContent()));
        inner.getChildren().add(new SectionCard("Restore",
            "Destructive. Requires an exact typed confirmation.", restoreContent()));

        Label note = new Label("Every backup, hash and path on this page stays on this device. "
            + "Nothing is uploaded.");
        note.getStyleClass().add("footer-hint");
        note.setWrapText(true);
        inner.getChildren().add(note);

        root.setContent(inner);
        return root;
    }

    private VBox backupContent() {
        VBox box = new VBox(10);
        box.getChildren().add(fieldLabel("Backup destination", destinationField));
        box.getChildren().add(destinationField);
        box.getChildren().add(new HBox(8, chooseDestinationButton, createBackupButton));
        Label encryptionValue = new Label(state.databaseEncryptionStatus());
        box.getChildren().add(statTile("Database encryption", encryptionValue));
        // A raw copy of the live database can capture a partial write and be unusable.
        box.getChildren().add(Ui.muted(
            "Never raw-copy the live database file while Tetherolide is running. "
            + "This uses the engine's consistent SQL export instead."));
        box.getChildren().add(backupResult);
        box.getChildren().add(backupStatus);
        return box;
    }

    private VBox verifyContent() {
        VBox box = new VBox(10);
        box.getChildren().add(fieldLabel("Backup folder", verifyPathField));
        box.getChildren().add(verifyPathField);
        box.getChildren().add(new HBox(8, chooseBackupButton, verifyButton));
        box.getChildren().add(Ui.muted(
            "Select any file in a backup folder; the manifest is a good choice. "
            + "Verification recalculates each hash and reports the first missing or changed file."));
        box.getChildren().add(verifyStatus);
        return box;
    }

    private VBox rotationContent() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted(
            "Each backup is written to its own timestamped backup-* folder. "
            + "When a new backup is created, the oldest folders beyond the retention "
            + "limit are removed automatically."));
        box.getChildren().add(Ui.muted(
            "Keep the destination on a separate disk if you need protection "
            + "against drive failure."));
        return box;
    }

    private VBox scheduleContent() {
        VBox box = new VBox(10);
        box.getChildren().add(fieldLabel("Interval in hours (0 keeps automatic backups off)",
            intervalField));
        box.getChildren().add(intervalField);
        box.getChildren().add(new HBox(8, saveIntervalButton));
        box.getChildren().add(statTile("Last automatic backup", scheduledLastBackup));
        box.getChildren().add(statTile("Last automatic result", scheduledLastResult));
        box.getChildren().add(Ui.muted(
            "An automatic backup is unverified until you run Verify on it. "
            + "A failure is recorded here and never hides an older good backup."));
        box.getChildren().add(scheduleStatus);
        return box;
    }

    private void refreshScheduleLabels() {
        long time = this.backupScheduler.getLastTime();
        this.scheduledLastBackup.setText(time <= 0 ? "Never" : formatTime(time));
        String result = this.backupScheduler.getLastResult();
        this.scheduledLastResult.setText(result == null || result.length() == 0
            ? "No automatic backup has run." : result);
        double hours = this.backupScheduler.getIntervalHours();
        this.scheduleStatus.setText(hours <= 0
            ? "Automatic backups are off."
            : "Automatic backups every " + formatHours(hours) + " hours.");
    }

    private static String formatHours(double hours) {
        if (hours == Math.floor(hours)) {
            return Long.toString((long) hours);
        }
        return Double.toString(hours);
    }

    private static String formatTime(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(millis));
    }

    private VBox manifestContent() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted(
            "Every backup holds database.sql and manifest.txt. The manifest records a "
            + "SHA-256 hash for the database export and for each attachment."));
        box.getChildren().add(Ui.muted(
            "Attachments are listed by relative path, so a backup whose hashes you have "
            + "checked can be moved to another machine and checked again there."));
        box.getChildren().add(Ui.muted(
            "Cleanup permanently removes attachments that no message references. "
            + "A 24-hour grace period keeps newer files in case a message is still being written."));
        box.getChildren().add(cleanupButton);
        box.getChildren().add(cleanupStatus);
        return box;
    }

    private VBox importContent() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted(
            "Single conversations are exported as JSON from the Chat environment and "
            + "imported back there. Full data lives in the local data directory."));
        box.getChildren().add(Ui.muted(
            "In portable mode that directory can move with the application; in installed "
            + "mode use the operating system's application-data location."));
        return box;
    }

    private VBox restoreContent() {
        VBox box = new VBox(10);
        box.getChildren().add(Ui.muted(
            "Restore writes a backup whose hashes you have checked into a separate, empty "
            + "data folder. Verify first; the live database directory is never a target."));
        box.getChildren().add(fieldLabel("Restore target folder", restoreTargetField));
        box.getChildren().add(restoreTargetField);
        box.getChildren().add(chooseRestoreTargetButton);
        box.getChildren().add(Ui.muted("Type the word exactly as shown to enable the button."));
        box.getChildren().add(fieldLabel("Confirmation", confirmField));
        box.getChildren().add(confirmField);
        box.getChildren().add(restoreButton);
        box.getChildren().add(restoreStatus);
        return box;
    }

    private Label fieldLabel(String text, TextField field) {
        Label label = new Label(text);
        label.getStyleClass().add("footer-hint");
        label.setLabelFor(field);
        return label;
    }

    private VBox statTile(String captionText, Label value) {
        value.getStyleClass().add("stat-value");
        value.setWrapText(true);
        Label caption = new Label(captionText);
        caption.getStyleClass().add("stat-label");
        VBox tile = new VBox(4, value, caption);
        tile.getStyleClass().add("card");
        return tile;
    }

    private void showBackupResult(Path path) {
        backupResult.getChildren().clear();
        lastBackupValue.setText(path.toString());
        backupResult.getChildren().add(statTile("Last backup (unverified)", lastBackupValue));
    }

    private boolean submit(Runnable task, Label statusLabel) {
        try {
            background.execute(task);
            return true;
        } catch (RejectedExecutionException error) {
            statusLabel.setText("Too many pending tasks; try again shortly.");
            return false;
        }
    }

    // Dialogs only run on the FX thread; the work itself is submitted to the pool.
    private Window window() {
        Scene scene = root.getScene();
        if (scene == null) {
            // why: the view is not attached to a window yet.
            return null;
        }
        return scene.getWindow();
    }

    private class ChooseDestinationHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Choose backup destination");
            chooser.setInitialDirectory(state.getDataDirectory().toFile());
            File chosen = chooser.showDialog(window());
            if (chosen == null) {
                return;
            }
            destinationDirectory = chosen.toPath().toAbsolutePath().normalize();
            destinationField.setText(destinationDirectory.toString());
            Ui.setStatusSuccess(backupStatus, "Destination set. No backup created yet.");
        }
    }

    private class CreateBackupHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (destinationDirectory == null) {
                Ui.setStatus(backupStatus, "Choose a destination first.");
                return;
            }
            Path target = destinationDirectory;
            createBackupButton.setDisable(true);
            Ui.setStatus(backupStatus, "Creating backup...");
            if (!submit(new BackupTask(target), backupStatus)) {
                createBackupButton.setDisable(false);
            }
        }
    }

    private class ChooseBackupHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Choose a backup manifest");
            chooser.setInitialDirectory(state.getDataDirectory().toFile());
            File chosen = chooser.showOpenDialog(window());
            if (chosen == null) {
                return;
            }
            // A manifest lives inside its backup folder; verify() expects that folder.
            Path parent = chosen.toPath().toAbsolutePath().normalize().getParent();
            if (parent == null) {
                Ui.setStatus(verifyStatus, "Choose a file inside a backup folder.");
                return;
            }
            verifyDirectory = parent;
            verifyPathField.setText(parent.toString());
            Ui.setStatusSuccess(verifyStatus, "Backup selected. Ready to verify.");
        }
    }

    private class ChooseRestoreTargetHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Choose restore target folder");
            chooser.setInitialDirectory(state.getDataDirectory().toFile());
            File chosen = chooser.showDialog(window());
            if (chosen == null) {
                return;
            }
            restoreTargetDirectory = chosen.toPath().toAbsolutePath().normalize();
            restoreTargetField.setText(restoreTargetDirectory.toString());
            Ui.setStatusSuccess(restoreStatus, "Restore target set. Verify the backup, then type RESTORE.");
        }
    }

    private class VerifyBackupHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (verifyDirectory == null) {
                Ui.setStatus(verifyStatus, "Choose a backup first.");
                return;
            }
            Path target = verifyDirectory;
            verifyButton.setDisable(true);
            Ui.setStatus(verifyStatus, "Verifying...");
            if (!submit(new VerifyTask(target), verifyStatus)) {
                verifyButton.setDisable(false);
            }
        }
    }

    private class RestoreHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (!CONFIRM_WORD.equals(confirmField.getText())) {
                Ui.setStatus(restoreStatus, "Type RESTORE exactly to enable restore.");
                return;
            }
            if (verifyDirectory == null) {
                Ui.setStatus(restoreStatus, "Choose a backup first.");
                return;
            }
            if (restoreTargetDirectory == null) {
                Ui.setStatus(restoreStatus, "Choose a separate restore target folder first.");
                return;
            }
            Path source = verifyDirectory;
            Path target = restoreTargetDirectory;
            Alert warning = new Alert(Alert.AlertType.WARNING);
            ThemeManager.install(warning, state);
            warning.setTitle("Confirm restore");
            warning.setHeaderText("Restore into " + target + "?");
            warning.setContentText("The target folder is replaced by the restored data. "
                + "If it already exists it must be empty; anything inside it is removed. "
                + "This cannot be undone.");
            warning.getButtonTypes().setAll(ButtonType.CANCEL, ButtonType.OK);
            warning.initOwner(window());
            Optional<ButtonType> answer = warning.showAndWait();
            if (!answer.isPresent() || answer.get() != ButtonType.OK) {
                return;
            }
            restoreRunning = true;
            restoreButton.setDisable(true);
            chooseRestoreTargetButton.setDisable(true);
            Ui.setStatus(restoreStatus, "Restoring into " + target + "...");
            if (!submit(new RestoreTask(source, target), restoreStatus)) {
                restoreRunning = false;
                restoreButton.setDisable(!CONFIRM_WORD.equals(confirmField.getText()));
                chooseRestoreTargetButton.setDisable(false);
            }
        }
    }

    private class CleanupHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            ThemeManager.install(alert, state);
            alert.setTitle("Cleanup unreferenced attachments");
            alert.setHeaderText("Delete unreferenced attachments?");
            alert.setContentText("Attachments with no message reference and older than 24 hours "
                + "are permanently deleted. This cannot be undone.");
            alert.initOwner(window());
            Optional<ButtonType> answer = alert.showAndWait();
            if (!answer.isPresent() || answer.get() != ButtonType.OK) {
                return;
            }
            cleanupButton.setDisable(true);
            Ui.setStatus(cleanupStatus, "Removing unreferenced attachments...");
            if (!submit(new CleanupTask(state.getAttachments(), new CleanupPosted()),
                    cleanupStatus)) {
                cleanupButton.setDisable(false);
            }
        }
    }

    private class SaveIntervalHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String text = intervalField.getText() == null ? "" : intervalField.getText().trim();
            double hours;
            try {
                hours = Double.parseDouble(text);
            } catch (NumberFormatException error) {
                Ui.setStatusError(scheduleStatus, "Enter a number of hours, or 0 to turn it off.");
                return;
            }
            if (hours < 0 || hours > 8760) {
                Ui.setStatusError(scheduleStatus, "Enter an interval between 0 and 8760 hours.");
                return;
            }
            saveIntervalButton.setDisable(true);
            Ui.setStatus(scheduleStatus, "Saving interval...");
            if (!submit(new SaveIntervalTask(hours), scheduleStatus)) {
                saveIntervalButton.setDisable(false);
            }
        }
    }

    private class ConfirmationListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source, String oldText,
                            String newText) {
            boolean confirmed = CONFIRM_WORD.equals(newText);
            restoreButton.setDisable(restoreRunning || !confirmed);
            if (!confirmed && !restoreRunning) {
                Ui.setStatus(restoreStatus, "Type RESTORE exactly to enable restore.");
            }
        }
    }

    /** Receives the cleanup outcome; an empty error message means success. */
    interface CleanupResult {
        void complete(String errorMessage);
    }

    /** Runs the store cleanup off the FX thread and reports one named result. */
    static final class CleanupTask implements Runnable {
        private final AttachmentStore attachments;
        private final CleanupResult result;

        CleanupTask(AttachmentStore storeValue, CleanupResult resultValue) {
            this.attachments = storeValue;
            this.result = resultValue;
        }

        public void run() {
            try {
                this.attachments.deleteUnreferenced();
                this.result.complete("");
            } catch (Exception error) {
                String message = error.getMessage();
                this.result.complete(message == null ? error.toString() : message);
            }
        }
    }

    private class CleanupPosted implements CleanupResult {
        public void complete(String errorMessage) {
            if (errorMessage.length() == 0) {
                Platform.runLater(new CleanupSucceeded());
            } else {
                Platform.runLater(new CleanupFailed(errorMessage));
            }
        }
    }

    /** Writes the interval setting off the FX thread, then reports back on it. */
    private class SaveIntervalTask implements Runnable {
        private final double hours;

        SaveIntervalTask(double value) {
            this.hours = value;
        }

        public void run() {
            try {
                backupScheduler.setIntervalHours(this.hours);
                Platform.runLater(new IntervalSaved(this.hours));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new IntervalSaveFailed(
                    message == null ? error.toString() : message));
            }
        }
    }

    private class IntervalSaved implements Runnable {
        private final double hours;

        IntervalSaved(double value) {
            this.hours = value;
        }

        public void run() {
            saveIntervalButton.setDisable(false);
            refreshScheduleLabels();
            Ui.setStatusSuccess(scheduleStatus, this.hours <= 0
                ? "Automatic backups are off."
                : "Automatic backups every " + formatHours(this.hours) + " hours.");
        }
    }

    private class IntervalSaveFailed implements Runnable {
        private final String message;

        IntervalSaveFailed(String value) {
            this.message = value;
        }

        public void run() {
            saveIntervalButton.setDisable(false);
            Ui.setStatusError(scheduleStatus, "Could not save the interval: " + this.message);
        }
    }

    private class BackupTask implements Runnable {
        private final Path target;

        BackupTask(Path value) {
            this.target = value;
        }

        public void run() {
            try {
                Path created = backups.backup(target);
                Platform.runLater(new BackupSucceeded(created));
            } catch (Exception error) {
                Platform.runLater(new BackupFailed(error.getMessage()));
            }
        }
    }

    private class VerifyTask implements Runnable {
        private final Path target;

        VerifyTask(Path value) {
            this.target = value;
        }

        public void run() {
            try {
                backups.verify(target);
                Platform.runLater(new VerifySucceeded());
            } catch (Exception error) {
                Platform.runLater(new VerifyFailed(error.getMessage()));
            }
        }
    }

    private class RestoreTask implements Runnable {
        private final Path source;
        private final Path target;

        RestoreTask(Path backupDirectory, Path targetDirectory) {
            this.source = backupDirectory;
            this.target = targetDirectory;
        }

        public void run() {
            try {
                backups.restore(source, target);
                Platform.runLater(new RestoreSucceeded(target));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new RestoreFailed(message == null ? error.toString() : message));
            }
        }
    }

    private class BackupSucceeded implements Runnable {
        private final Path created;

        BackupSucceeded(Path value) {
            this.created = value;
        }

        public void run() {
            createBackupButton.setDisable(false);
            showBackupResult(created);
            Ui.setStatusSuccess(backupStatus,
                "Backup created but not verified. Run Verify before relying on it.");
        }
    }

    private class BackupFailed implements Runnable {
        private final String message;

        BackupFailed(String value) {
            this.message = value;
        }

        public void run() {
            createBackupButton.setDisable(false);
            Ui.setStatusError(backupStatus, "Backup failed: " + message);
        }
    }

    private class VerifySucceeded implements Runnable {
        public void run() {
            verifyButton.setDisable(false);
            Ui.setStatusSuccess(verifyStatus, "Verified: every recorded hash matches.");
        }
    }

    private class VerifyFailed implements Runnable {
        private final String message;

        VerifyFailed(String value) {
            this.message = value;
        }

        public void run() {
            verifyButton.setDisable(false);
            Ui.setStatusError(verifyStatus, "Verification failed: " + message);
        }
    }

    private class RestoreSucceeded implements Runnable {
        private final Path target;

        RestoreSucceeded(Path value) {
            this.target = value;
        }

        public void run() {
            restoreRunning = false;
            restoreButton.setDisable(!CONFIRM_WORD.equals(confirmField.getText()));
            chooseRestoreTargetButton.setDisable(false);
            Ui.setStatusSuccess(restoreStatus, "Restore complete. Data is in " + target + ".");
        }
    }

    private class RestoreFailed implements Runnable {
        private final String message;

        RestoreFailed(String value) {
            this.message = value;
        }

        public void run() {
            restoreRunning = false;
            restoreButton.setDisable(!CONFIRM_WORD.equals(confirmField.getText()));
            chooseRestoreTargetButton.setDisable(false);
            Ui.setStatusError(restoreStatus, "Restore failed: " + message);
        }
    }

    private class CleanupSucceeded implements Runnable {
        public void run() {
            cleanupButton.setDisable(false);
            Ui.setStatusSuccess(cleanupStatus, "Cleanup complete. Unreferenced attachments older than 24 hours were removed.");
        }
    }

    private class CleanupFailed implements Runnable {
        private final String message;

        CleanupFailed(String value) {
            this.message = value;
        }

        public void run() {
            cleanupButton.setDisable(false);
            Ui.setStatusError(cleanupStatus, "Cleanup failed: " + message);
        }
    }
}
