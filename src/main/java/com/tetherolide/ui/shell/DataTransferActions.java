package com.tetherolide.ui.shell;

import com.tetherolide.app.AppState;
import java.nio.file.Path;
import javafx.application.Platform;

/** Export and import work that runs off the FX thread and reports back on it. */
final class DataTransferActions {

    private final AppState state;
    private final ShellDialogs dialogs;
    private final MainShell shell;

    DataTransferActions(AppState stateValue, ShellDialogs dialogsValue, MainShell shellValue) {
        this.state = stateValue;
        this.dialogs = dialogsValue;
        this.shell = shellValue;
    }

    void export(Path destination) {
        try {
            state.getExecutor().submit(new ExportTask(destination));
        } catch (RuntimeException error) {
            shell.reportExportFailure(error.getMessage());
            dialogs.showError("Export failed", error.getMessage());
        }
    }

    void importBackup(Path source) {
        try {
            state.getExecutor().submit(new ImportTask(source, state.getDataDirectory()));
        } catch (RuntimeException error) {
            shell.reportImportFailure(error.getMessage());
            dialogs.showError("Import failed", error.getMessage());
        }
    }

    private class ExportTask implements Runnable {
        private final Path destination;

        ExportTask(Path destinationValue) {
            this.destination = destinationValue;
        }

        public void run() {
            try {
                Path backup = state.getBackups().backup(this.destination);
                Platform.runLater(new ShowMessage("Export complete",
                    "Backup written to " + backup));
            } catch (RuntimeException error) {
                shell.reportExportFailure(error.getMessage());
                Platform.runLater(new ShowError("Export failed", error.getMessage()));
            }
        }
    }

    private class ImportTask implements Runnable {
        private final Path source;
        private final Path target;

        ImportTask(Path sourceValue, Path targetValue) {
            this.source = sourceValue;
            this.target = targetValue;
        }

        public void run() {
            try {
                state.getBackups().verify(this.source);
                state.getBackups().restore(this.source, this.target);
                Platform.runLater(new ShowMessage("Import complete",
                    "Restart Tetherolide to use the restored data."));
            } catch (RuntimeException error) {
                shell.reportImportFailure(error.getMessage());
                Platform.runLater(new ShowError("Import failed", error.getMessage()));
            }
        }
    }

    private class ShowMessage implements Runnable {
        private final String title;
        private final String message;

        ShowMessage(String titleValue, String messageValue) {
            this.title = titleValue;
            this.message = messageValue;
        }

        public void run() {
            dialogs.showInfo(this.title, this.message);
        }
    }

    private class ShowError implements Runnable {
        private final String title;
        private final String message;

        ShowError(String titleValue, String messageValue) {
            this.title = titleValue;
            this.message = messageValue;
        }

        public void run() {
            dialogs.showError(this.title, this.message);
        }
    }
}
