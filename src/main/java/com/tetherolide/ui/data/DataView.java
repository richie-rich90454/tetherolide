package com.tetherolide.ui.data;

import com.tetherolide.app.AppState;
import com.tetherolide.storage.AttachmentStore;
import com.tetherolide.storage.BackupScheduler;
import com.tetherolide.storage.BackupService;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.Callback;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Backup operations page: one toolbar, a backup history table and compact
 * housekeeping. Destructive actions live in the overflow menu and are confirmed.
 */
public class DataView {

    private static final String CONFIRM_WORD = "RESTORE";
    private static final String BACKUP_PREFIX = "backup-";

    private final AppState state;
    private final BackupService backups;
    private final BackupScheduler backupScheduler;
    private final ScrollPane root = new ScrollPane();
    // A bounded queue keeps repeated clicks from accumulating backup work.
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("data"), new ThreadPoolExecutor.AbortPolicy());

    private final TextField destinationField = new TextField();
    private final TextField intervalField = new TextField();
    private final TextField historyFilter = new TextField();
    private final Label status = Ui.status("Choose a destination to begin.");
    private final Label scheduledLastBackup = new Label("Never");
    private final Label scheduledLastResult = new Label("No automatic backup has run.");
    private final Label encryptionValue = new Label();

    private final TableView<BackupRow> historyTable = new TableView<BackupRow>();
    private final ObservableList<BackupRow> historyRows = FXCollections.observableArrayList();
    private final ArrayList<BackupRow> allHistoryRows = new ArrayList<BackupRow>();
    // Verification lives in memory only; the table never claims more than this session knows.
    private final HashMap<String, String> verifyResults = new HashMap<String, String>();

    private final Button chooseDestinationButton = Ui.button(
        "Choose destination", "ghost-button", new ChooseDestinationHandler());
    private final Button createBackupButton = Ui.button(
        "Create backup", "primary-button", new CreateBackupHandler());
    private final Button verifyButton = Ui.button(
        "Verify", "subtle-button", new VerifyBackupHandler());
    private final Button saveIntervalButton = Ui.button(
        "Save interval", "subtle-button", new SaveIntervalHandler());
    private final MenuButton moreActions = new MenuButton("More");
    private final MenuItem restoreItem = new MenuItem("Restore...");
    private final MenuItem cleanupItem = new MenuItem("Cleanup unreferenced attachments");

    private volatile Path destinationDirectory;

    public DataView(AppState stateValue) {
        this.state = stateValue;
        this.backups = stateValue.getBackups();
        this.backupScheduler = stateValue.getBackupScheduler();
        this.destinationField.setEditable(false);
        this.destinationField.setPromptText("Choose a backup destination");
        this.destinationField.setAccessibleText("Backup destination folder");
        this.historyFilter.setPromptText("Filter backups");
        this.historyFilter.setAccessibleText("Filter the backup history");
        this.intervalField.setPromptText("Hours between automatic backups; 0 turns them off");
        this.intervalField.setText(formatHours(this.backupScheduler.getIntervalHours()));
        this.intervalField.setAccessibleText("Automatic backup interval in hours");
        this.encryptionValue.getStyleClass().add("stat-value");
        this.encryptionValue.setText(stateValue.databaseEncryptionStatus());
        this.scheduledLastBackup.getStyleClass().add("stat-value");
        this.scheduledLastResult.getStyleClass().add("stat-value");
        this.scheduledLastResult.setWrapText(true);
        this.historyFilter.textProperty().addListener(new HistoryFilterListener());
        this.restoreItem.setOnAction(new RestoreHandler());
        this.cleanupItem.setOnAction(new CleanupHandler());
        this.moreActions.getItems().addAll(this.restoreItem,
            new SeparatorMenuItem(), this.cleanupItem);
        this.configureHistoryTable();
        FocusSupport.install(this.chooseDestinationButton, "Choose the backup destination folder");
        FocusSupport.install(this.createBackupButton, "Create a consistent backup");
        FocusSupport.install(this.verifyButton, "Verify the selected backup hashes");
        FocusSupport.install(this.saveIntervalButton, "Save the automatic backup interval");
        FocusSupport.install(this.moreActions, "More backup and cleanup actions");
        this.refreshScheduleLabels();
    }

    public Parent root() {
        root.getStyleClass().add("page");
        root.setFitToWidth(true);

        VBox inner = new VBox();
        inner.getStyleClass().add("page-inner");
        inner.setId("data-page");
        inner.getChildren().add(new PageHeader("Data",
            "Backups, verification, restore and housekeeping",
            new HBox(8, Ui.chip("Local only"))));
        inner.getChildren().add(toolbar());
        inner.getChildren().add(historyTable);
        inner.getChildren().add(status);
        inner.getChildren().add(housekeeping());

        Label note = new Label("Every backup, hash and path on this page stays on this device. "
            + "Nothing is uploaded.");
        note.getStyleClass().add("footer-hint");
        note.setWrapText(true);
        inner.getChildren().add(note);

        root.setContent(inner);
        return root;
    }

    private HBox toolbar() {
        HBox bar = new HBox(8);
        bar.setId("data-toolbar");
        bar.setAlignment(Pos.CENTER_LEFT);
        Label caption = new Label("Destination");
        caption.getStyleClass().add("stat-label");
        caption.setLabelFor(destinationField);
        HBox.setHgrow(destinationField, Priority.ALWAYS);
        bar.getChildren().addAll(caption, destinationField, chooseDestinationButton,
            createBackupButton, verifyButton, historyFilter, moreActions);
        return bar;
    }

    private void configureHistoryTable() {
        historyTable.setId("data-history");
        historyTable.setItems(historyRows);
        historyTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        historyTable.setAccessibleText("Backup history");
        historyTable.setPlaceholder(Ui.muted("Choose a destination to list backups."));
        historyTable.getColumns().add(historyColumn("Time", 0, 150));
        historyTable.getColumns().add(historyColumn("Size", 1, 90));
        historyTable.getColumns().add(historyColumn("Verified", 2, 90));
        historyTable.getColumns().add(historyColumn("Result", 3, 200));
    }

    private TableColumn<BackupRow, String> historyColumn(String title, final int field,
            double width) {
        TableColumn<BackupRow, String> column = new TableColumn<BackupRow, String>(title);
        column.setPrefWidth(width);
        column.setSortable(false);
        column.setCellValueFactory(new Callback<
                TableColumn.CellDataFeatures<BackupRow, String>, ObservableValue<String>>() {
            public ObservableValue<String> call(
                    TableColumn.CellDataFeatures<BackupRow, String> cell) {
                BackupRow row = cell.getValue();
                String value;
                if (field == 0) {
                    value = formatTime(row.getTimeMillis());
                } else if (field == 1) {
                    value = formatSize(row.getSizeBytes());
                } else if (field == 2) {
                    value = row.getVerified();
                } else {
                    value = row.getResult();
                }
                return new ReadOnlyStringWrapper(value);
            }
        });
        return column;
    }

    private VBox housekeeping() {
        VBox box = new VBox(8);
        box.setId("data-housekeeping");
        box.getChildren().add(Ui.heading("Housekeeping"));

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(6);
        grid.add(caption("Automatic backup", intervalField), 0, 0);
        grid.add(new HBox(8, intervalField, saveIntervalButton), 1, 0);
        grid.add(caption("Last automatic backup", scheduledLastBackup), 0, 1);
        grid.add(scheduledLastBackup, 1, 1);
        grid.add(caption("Last automatic result", scheduledLastResult), 0, 2);
        grid.add(scheduledLastResult, 1, 2);
        grid.add(caption("Retention"), 0, 3);
        grid.add(Ui.muted("Old backups are pruned automatically when a new backup is created."),
            1, 3);
        grid.add(caption("Database encryption", encryptionValue), 0, 4);
        grid.add(encryptionValue, 1, 4);
        box.getChildren().add(grid);

        box.getChildren().add(Ui.muted(
            "Attachments cleanup permanently removes files that no message references. "
            + "A 24-hour grace period keeps newer files in case a message is still being "
            + "written; the action is confirmed before anything is deleted."));
        box.getChildren().add(Ui.muted(
            "Conversations are exported and imported as JSON from the Chat environment. "
            + "In portable mode the whole data directory can move with the application."));
        return box;
    }

    private Label caption(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("stat-label");
        return label;
    }

    private Label caption(String text, Node control) {
        Label label = caption(text);
        label.setLabelFor(control);
        return label;
    }

    private void refreshScheduleLabels() {
        long time = this.backupScheduler.getLastTime();
        this.scheduledLastBackup.setText(time <= 0 ? "Never" : formatTime(time));
        String result = this.backupScheduler.getLastResult();
        this.scheduledLastResult.setText(result == null || result.length() == 0
            ? "No automatic backup has run." : result);
        double hours = this.backupScheduler.getIntervalHours();
        Ui.setStatus(status, hours <= 0
            ? "Automatic backups are off."
            : "Automatic backups every " + formatHours(hours) + " hours.");
    }

    static String formatHours(double hours) {
        if (hours == Math.floor(hours)) {
            return Long.toString((long) hours);
        }
        return Double.toString(hours);
    }

    static String formatTime(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(millis));
    }

    static String formatSize(long bytes) {
        if (bytes <= 0L) {
            return "0 B";
        }
        if (bytes >= 1024L * 1024L * 1024L) {
            return (bytes / (1024L * 1024L * 1024L)) + " GiB";
        }
        if (bytes >= 1024L * 1024L) {
            return (bytes / (1024L * 1024L)) + " MiB";
        }
        if (bytes >= 1024L) {
            return (bytes / 1024L) + " KiB";
        }
        return bytes + " B";
    }

    /** Parses the creation time from a backup-&lt;millis&gt; folder name, or -1. */
    static long backupTimestamp(String folderName) {
        if (folderName == null || !folderName.startsWith(BACKUP_PREFIX)) {
            return -1L;
        }
        String rest = folderName.substring(BACKUP_PREFIX.length());
        int suffix = rest.indexOf('-');
        String digits = suffix < 0 ? rest : rest.substring(0, suffix);
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException error) {
            return -1L;
        }
    }

    static boolean matchesQuery(String text, String query) {
        if (query == null || query.trim().length() == 0) {
            return true;
        }
        if (text == null) {
            return false;
        }
        return text.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT));
    }

    private void applyFilter() {
        String query = historyFilter.getText();
        historyRows.clear();
        for (int index = 0; index < allHistoryRows.size(); index++) {
            BackupRow row = allHistoryRows.get(index);
            if (matchesQuery(row.getPath(), query)) {
                historyRows.add(row);
            }
        }
    }

    private void scanHistory() {
        Path directory = destinationDirectory;
        if (directory == null) {
            Ui.setStatus(status, "Choose a destination first.");
            return;
        }
        Ui.setStatus(status, "Reading backups in " + directory + "...");
        submit(new ScanTask(directory), status);
    }

    private Path selectedBackupPath() {
        BackupRow row = historyTable.getSelectionModel().getSelectedItem();
        if (row == null) {
            // why: nothing is selected yet, so there is no backup path to return.
            return null;
        }
        return Paths.get(row.getPath());
    }

    private Path chooseBackupFolder(String title) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.setInitialDirectory(state.getDataDirectory().toFile());
        File chosen = chooser.showOpenDialog(window());
        if (chosen == null) {
            // why: the user cancelled the file chooser.
            return null;
        }
        // A manifest lives inside its backup folder; the service expects that folder.
        Path parent = chosen.toPath().toAbsolutePath().normalize().getParent();
        if (parent == null) {
            Ui.setStatus(status, "Choose a file inside a backup folder.");
        }
        return parent;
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

    private static long directorySize(File file) {
        if (file == null) {
            return 0L;
        }
        if (!file.isDirectory() || Files.isSymbolicLink(file.toPath())) {
            return file.length();
        }
        File[] children = file.listFiles();
        long total = 0L;
        if (children != null) {
            for (int index = 0; index < children.length; index++) {
                total += directorySize(children[index]);
            }
        }
        return total;
    }

    /** One row of the backup history table; immutable and rebuilt after each scan. */
    static final class BackupRow {
        private final String path;
        private final long timeMillis;
        private final long sizeBytes;
        private final String verified;
        private final String result;

        BackupRow(String pathValue, long timeValue, long sizeValue,
                String verifiedValue, String resultValue) {
            this.path = pathValue;
            this.timeMillis = timeValue;
            this.sizeBytes = sizeValue;
            this.verified = verifiedValue;
            this.result = resultValue;
        }

        String getPath() {
            return path;
        }

        long getTimeMillis() {
            return timeMillis;
        }

        long getSizeBytes() {
            return sizeBytes;
        }

        String getVerified() {
            return verified;
        }

        String getResult() {
            return result;
        }
    }

    private static final class NewestFirst implements Comparator<BackupRow> {
        public int compare(BackupRow first, BackupRow second) {
            if (first.getTimeMillis() == second.getTimeMillis()) {
                return second.getPath().compareTo(first.getPath());
            }
            return Long.compare(second.getTimeMillis(), first.getTimeMillis());
        }
    }

    private class HistoryFilterListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source, String oldText,
                String newText) {
            applyFilter();
        }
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
            Ui.setStatusSuccess(status, "Destination set. No backup created yet.");
            scanHistory();
        }
    }

    private class CreateBackupHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            if (destinationDirectory == null) {
                Ui.setStatus(status, "Choose a destination first.");
                return;
            }
            Path target = destinationDirectory;
            createBackupButton.setDisable(true);
            Ui.setStatus(status, "Creating backup...");
            if (!submit(new BackupTask(target), status)) {
                createBackupButton.setDisable(false);
            }
        }
    }

    private class VerifyBackupHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Path target = selectedBackupPath();
            if (target == null) {
                target = chooseBackupFolder("Choose a backup manifest");
            }
            if (target == null) {
                return;
            }
            verifyButton.setDisable(true);
            Ui.setStatus(status, "Verifying " + target + "...");
            if (!submit(new VerifyTask(target), status)) {
                verifyButton.setDisable(false);
            }
        }
    }

    private class RestoreHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Path source = selectedBackupPath();
            if (source == null) {
                source = chooseBackupFolder("Choose a backup to restore");
            }
            if (source == null) {
                return;
            }
            RestoreDialog dialog = new RestoreDialog(source);
            Path target = dialog.show();
            if (target == null) {
                return;
            }
            Ui.setStatus(status, "Restoring into " + target + "...");
            submit(new RestoreTask(source, target), status);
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
            Ui.setStatus(status, "Removing unreferenced attachments...");
            submit(new CleanupTask(state.getAttachments(), new CleanupPosted()), status);
        }
    }

    private class SaveIntervalHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String text = intervalField.getText() == null ? "" : intervalField.getText().trim();
            double hours;
            try {
                hours = Double.parseDouble(text);
            } catch (NumberFormatException error) {
                Ui.setStatusError(status, "Enter a number of hours, or 0 to turn it off.");
                return;
            }
            if (hours < 0 || hours > 8760) {
                Ui.setStatusError(status, "Enter an interval between 0 and 8760 hours.");
                return;
            }
            saveIntervalButton.setDisable(true);
            Ui.setStatus(status, "Saving interval...");
            if (!submit(new SaveIntervalTask(hours), status)) {
                saveIntervalButton.setDisable(false);
            }
        }
    }

    /** Confirmed restore form; the target is chosen here and the word gates the button. */
    private final class RestoreDialog {
        private final Path backupDirectory;
        private final TextField targetField = new TextField();
        private final TextField confirmField = new TextField();
        private Node restoreNode;
        private Path target;

        RestoreDialog(Path backup) {
            this.backupDirectory = backup;
        }

        Path show() {
            Dialog<ButtonType> dialog = new Dialog<ButtonType>();
            ThemeManager.install(dialog, state);
            dialog.initOwner(window());
            dialog.setTitle("Restore backup");
            dialog.setHeaderText("Restore into a separate, empty folder");
            ButtonType restoreType = new ButtonType("Restore", ButtonBar.ButtonData.OK_DONE);
            dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, restoreType);

            targetField.setEditable(false);
            targetField.setPromptText("Choose a restore target folder");
            targetField.setAccessibleText("Restore target folder");
            confirmField.setPromptText("Type RESTORE to confirm");
            confirmField.setAccessibleText("Restore confirmation word");
            confirmField.textProperty().addListener(new ConfirmListener());

            Label warning = Ui.muted("The target folder is replaced by the restored data. "
                + "If it already exists it must be empty; anything inside it is removed. "
                + "This cannot be undone.");
            warning.setWrapText(true);
            Button chooseTarget = Ui.button("Choose target folder", "subtle-button",
                new ChooseTargetHandler());
            restoreNode = dialog.getDialogPane().lookupButton(restoreType);
            restoreNode.setDisable(true);

            Label confirmation = new Label("Confirmation");
            confirmation.setLabelFor(confirmField);
            VBox content = new VBox(8, warning, targetField, chooseTarget,
                confirmation, confirmField,
                Ui.status("Source: " + backupDirectory));
            dialog.getDialogPane().setContent(content);
            Optional<ButtonType> answer = dialog.showAndWait();
            if (answer.isPresent() && answer.get() == restoreType) {
                return target;
            }
            // why: the dialog was cancelled, so there is no target to restore into.
            return null;
        }

        private void updateRestoreState() {
            if (restoreNode != null) {
                restoreNode.setDisable(target == null
                    || !CONFIRM_WORD.equals(confirmField.getText()));
            }
        }

        private final class ChooseTargetHandler implements EventHandler<ActionEvent> {
            public void handle(ActionEvent event) {
                DirectoryChooser chooser = new DirectoryChooser();
                chooser.setTitle("Choose restore target folder");
                chooser.setInitialDirectory(state.getDataDirectory().toFile());
                File chosen = chooser.showDialog(window());
                if (chosen == null) {
                    return;
                }
                target = chosen.toPath().toAbsolutePath().normalize();
                targetField.setText(target.toString());
                updateRestoreState();
            }
        }

        private final class ConfirmListener implements ChangeListener<String> {
            public void changed(ObservableValue<? extends String> source, String oldText,
                    String newText) {
                updateRestoreState();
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
            Ui.setStatusSuccess(status, this.hours <= 0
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
            Ui.setStatusError(status, "Could not save the interval: " + this.message);
        }
    }

    private class ScanTask implements Runnable {
        private final Path directory;

        ScanTask(Path value) {
            this.directory = value;
        }

        public void run() {
            ArrayList<BackupRow> rows = new ArrayList<BackupRow>();
            String error = null;
            try {
                File[] entries = this.directory.toFile().listFiles();
                if (entries != null) {
                    for (int index = 0; index < entries.length; index++) {
                        File entry = entries[index];
                        if (!entry.isDirectory() || !entry.getName().startsWith(BACKUP_PREFIX)) {
                            continue;
                        }
                        long time = backupTimestamp(entry.getName());
                        if (time <= 0L) {
                            time = entry.lastModified();
                        }
                        rows.add(new BackupRow(entry.getPath(), time, directorySize(entry),
                            "No", "Not checked"));
                    }
                }
            } catch (RuntimeException failure) {
                error = failure.getMessage() == null ? failure.toString()
                    : failure.getMessage();
            }
            Platform.runLater(new ApplyHistory(rows, error, this.directory));
        }
    }

    private class ApplyHistory implements Runnable {
        private final List<BackupRow> rows;
        private final String error;
        private final Path directory;

        ApplyHistory(List<BackupRow> values, String errorValue, Path directoryValue) {
            this.rows = values;
            this.error = errorValue;
            this.directory = directoryValue;
        }

        public void run() {
            ArrayList<BackupRow> sorted = new ArrayList<BackupRow>();
            int unchecked = 0;
            for (int index = 0; index < this.rows.size(); index++) {
                BackupRow row = this.rows.get(index);
                String checked = verifyResults.get(row.getPath());
                if (checked == null) {
                    unchecked++;
                }
                sorted.add(new BackupRow(row.getPath(), row.getTimeMillis(),
                    row.getSizeBytes(), "Verified".equals(checked) ? "Yes" : "No",
                    checked == null ? "Not checked" : checked));
            }
            Collections.sort(sorted, new NewestFirst());
            allHistoryRows.clear();
            allHistoryRows.addAll(sorted);
            applyFilter();
            if (this.error == null) {
                String message = sorted.size() + " backup(s) in " + this.directory;
                if (unchecked > 0) {
                    message += "; " + unchecked + " not checked";
                }
                Ui.setStatusSuccess(status, message + ".");
            } else {
                Ui.setStatusError(status, "Could not read backups: " + this.error);
            }
        }
    }

    private class BackupTask implements Runnable {
        private final Path target;

        BackupTask(Path value) {
            this.target = value;
        }

        public void run() {
            try {
                Path created = backups.backup(this.target);
                Platform.runLater(new BackupSucceeded(created));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new BackupFailed(
                    message == null ? error.toString() : message));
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
                backups.verify(this.target);
                Platform.runLater(new VerifySucceeded(this.target));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new VerifyFailed(this.target,
                    message == null ? error.toString() : message));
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
                backups.restore(this.source, this.target);
                Platform.runLater(new RestoreSucceeded(this.target));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new RestoreFailed(
                    message == null ? error.toString() : message));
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
            Ui.setStatusSuccess(status, "Backup created but not verified: " + this.created);
            scanHistory();
        }
    }

    private class BackupFailed implements Runnable {
        private final String message;

        BackupFailed(String value) {
            this.message = value;
        }

        public void run() {
            createBackupButton.setDisable(false);
            Ui.setStatusError(status, "Backup failed: " + this.message);
        }
    }

    private class VerifySucceeded implements Runnable {
        private final Path target;

        VerifySucceeded(Path value) {
            this.target = value;
        }

        public void run() {
            verifyButton.setDisable(false);
            verifyResults.put(this.target.toString(), "Verified");
            Ui.setStatusSuccess(status, "Verified: every recorded hash matches in "
                + this.target + ".");
            scanHistory();
        }
    }

    private class VerifyFailed implements Runnable {
        private final Path target;
        private final String message;

        VerifyFailed(Path pathValue, String value) {
            this.target = pathValue;
            this.message = value;
        }

        public void run() {
            verifyButton.setDisable(false);
            verifyResults.put(this.target.toString(), "Failed");
            Ui.setStatusError(status, "Verification failed: " + this.message);
            scanHistory();
        }
    }

    private class RestoreSucceeded implements Runnable {
        private final Path target;

        RestoreSucceeded(Path value) {
            this.target = value;
        }

        public void run() {
            Ui.setStatusSuccess(status, "Restore complete. Data is in " + this.target + ".");
        }
    }

    private class RestoreFailed implements Runnable {
        private final String message;

        RestoreFailed(String value) {
            this.message = value;
        }

        public void run() {
            Ui.setStatusError(status, "Restore failed: " + this.message);
        }
    }

    private class CleanupSucceeded implements Runnable {
        public void run() {
            Ui.setStatusSuccess(status, "Cleanup complete. Unreferenced attachments older "
                + "than 24 hours were removed.");
        }
    }

    private class CleanupFailed implements Runnable {
        private final String message;

        CleanupFailed(String value) {
            this.message = value;
        }

        public void run() {
            Ui.setStatusError(status, "Cleanup failed: " + this.message);
        }
    }
}
