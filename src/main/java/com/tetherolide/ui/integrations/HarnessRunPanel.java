package com.tetherolide.ui.integrations;

import com.tetherolide.app.AppState;
import com.tetherolide.harness.HarnessAdapter;
import com.tetherolide.harness.HarnessDescriptor;
import com.tetherolide.harness.HarnessListener;
import com.tetherolide.policy.ErrorText;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.TextFormat;
import com.tetherolide.ui.components.Ui;
import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.AccessibleRole;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Runs a prompt through a configured external harness with bounded, sanitized output. */
public final class HarnessRunPanel {

    private static final int MAX_OUTPUT_CHARS = 40000;
    private static final int MAX_EVENT_CHARS = 2000;
    static final String NO_HARNESS_MESSAGE =
        "Add a harness executable or URL in Settings to run prompts here.";

    private final AppState state;
    private final ArrayList<HarnessAdapter> adapters = new ArrayList<HarnessAdapter>();
    private final ObservableList<String> names = FXCollections.observableArrayList();
    private final ComboBox<String> harnessBox = new ComboBox<String>(names);
    private final TextArea promptField = new TextArea();
    private final Button runButton = Ui.button("Run on harness", "primary-button",
        new RunHandler());
    private final Button cancelButton = Ui.button("Cancel", "danger-button",
        new CancelHandler());
    private final TextArea output = new TextArea();
    private final Label status = Ui.status("");
    private final BoundedOutput log = new BoundedOutput(MAX_OUTPUT_CHARS);
    private volatile String activeSession = "";
    private volatile boolean running;

    public HarnessRunPanel(AppState stateValue) {
        this.state = stateValue;
        status.setAccessibleRole(AccessibleRole.TEXT);
        Ui.setStatus(status, "Loading harnesses...");
        boolean loadFailed = false;
        try {
            List<HarnessAdapter> found = state.getHarnesses().all();
            for (int index = 0; index < found.size(); index++) {
                HarnessDescriptor descriptor = found.get(index).descriptor();
                if (descriptor.isAvailable()) {
                    adapters.add(found.get(index));
                    names.add(descriptor.getDisplayName());
                }
            }
        } catch (RuntimeException error) {
            loadFailed = true;
            Ui.setStatusError(status, "Could not load harnesses: " + error.getMessage());
        }
        if (names.size() > 0) {
            harnessBox.getSelectionModel().select(0);
        }
        harnessBox.setPromptText("Select a harness");
        promptField.setPromptText("Prompt for the external harness");
        promptField.setWrapText(true);
        promptField.setPrefRowCount(3);
        output.setEditable(false);
        output.setPrefRowCount(10);
        output.setWrapText(false);
        output.setId("harness-output");
        output.getStyleClass().add("monospace");
        FocusSupport.install(harnessBox, "External harness");
        FocusSupport.install(promptField, "Prompt for the external harness");
        FocusSupport.install(output, "Harness output, read only");
        cancelButton.setDisable(true);
        harnessBox.setDisable(adapters.size() == 0);
        promptField.setDisable(adapters.size() == 0);
        updateRunButton();
        if (!loadFailed) {
            // why: the empty state already names the missing harness; the status
            // line stays free for run feedback.
            Ui.setStatus(status, "");
        }
        FocusSupport.install(runButton, "Run the prompt on the selected external harness");
        FocusSupport.install(cancelButton, "Cancel the active external harness run");
    }

    public Parent root() {
        VBox box = new VBox(8);
        if (adapters.size() == 0) {
            box.getChildren().add(new EmptyState("integrations",
                "No external harness configured", NO_HARNESS_MESSAGE));
        }
        Label harnessLabel = new Label("Harness");
        harnessLabel.setLabelFor(harnessBox);
        HBox harnessRow = new HBox(8, harnessLabel, harnessBox);
        HBox.setHgrow(harnessBox, Priority.ALWAYS);
        Label promptLabel = new Label("Prompt");
        promptLabel.setLabelFor(promptField);
        HBox actions = new HBox(8, runButton, cancelButton, Ui.spacer(), status);
        box.getChildren().addAll(harnessRow, promptLabel, promptField, actions, output);
        return box;
    }

    /** The Run action needs a configured adapter and no active run. */
    static boolean runEnabled(int adapterCount, boolean runningValue) {
        return adapterCount > 0 && !runningValue;
    }

    private void updateRunButton() {
        runButton.setDisable(!runEnabled(adapters.size(), running));
    }

    private void run() {
        if (running) {
            Ui.setStatus(status, "A harness run is already active.");
            return;
        }
        int index = harnessBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= adapters.size()) {
            Ui.setStatusError(status, "Configure an external harness in Settings first.");
            return;
        }
        String prompt = promptField.getText();
        if (prompt == null || prompt.trim().length() == 0) {
            Ui.setStatusError(status, "Enter a prompt before running.");
            return;
        }
        running = true;
        updateRunButton();
        cancelButton.setDisable(false);
        append("Starting " + names.get(index) + "...\n");
        Ui.setStatus(status, "Creating a harness session in the background...");
        try {
            state.getExecutor().submit(new RunTask(adapters.get(index), prompt));
        } catch (RuntimeException error) {
            finish();
            Ui.setStatusError(status, "Could not start harness: " + error.getMessage());
        }
    }

    private void cancel() {
        String session = activeSession;
        if (session.length() == 0) {
            Ui.setStatus(status, "No active harness session to cancel.");
            return;
        }
        Ui.setStatus(status, "Cancelling harness session...");
        try {
            state.getExecutor().submit(new CancelTask(session));
        } catch (RuntimeException error) {
            Ui.setStatusError(status, "Could not cancel harness: " + error.getMessage());
        }
    }

    private void finish() {
        running = false;
        activeSession = "";
        updateRunButton();
        cancelButton.setDisable(true);
    }

    private void append(String text) {
        // why: one pending UI update renders the whole bounded log, so bursts of
        // events cost O(n) instead of O(n) each.
        if (log.append(text)) {
            Platform.runLater(new OutputPosted());
        }
    }

    /** Bounded text buffer that coalesces updates into one pending render. */
    public static final class BoundedOutput {

        private final StringBuilder text = new StringBuilder();
        private final int limit;
        private boolean pending;

        public BoundedOutput(int limitValue) {
            this.limit = limitValue > 0 ? limitValue : 1;
        }

        public synchronized boolean append(String value) {
            if (value != null) {
                this.text.append(value);
            }
            if (this.text.length() > this.limit) {
                this.text.delete(0, this.text.length() - this.limit);
            }
            if (this.pending) {
                return false;
            }
            this.pending = true;
            return true;
        }

        public synchronized String take() {
            this.pending = false;
            return this.text.toString();
        }
    }

    private final class RunHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            run();
        }
    }

    private final class CancelHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            cancel();
        }
    }

    private final class RunTask implements Runnable {

        private final HarnessAdapter adapter;
        private final String prompt;

        RunTask(HarnessAdapter adapterValue, String promptValue) {
            this.adapter = adapterValue;
            this.prompt = promptValue;
        }

        public void run() {
            try {
                String session = adapter.createSession(state.getWorkspace().toString());
                activeSession = session;
                append("Session " + session + " created.\n");
                adapter.submit(session, this.prompt, new HarnessEvents());
            } catch (Exception error) {
                Platform.runLater(new RunFailed(ErrorText.safe(error.getMessage(),
                    "Harness request failed")));
            }
        }
    }

    private final class CancelTask implements Runnable {

        private final String session;

        CancelTask(String sessionValue) {
            this.session = sessionValue;
        }

        public void run() {
            try {
                HarnessAdapter adapter = selectedAdapter();
                if (adapter != null) {
                    adapter.cancel(this.session);
                    Platform.runLater(new CancelledPosted());
                }
            } catch (Exception error) {
                Platform.runLater(new RunFailed(ErrorText.safe(error.getMessage(),
                    "Harness cancel failed")));
            }
        }
    }

    private HarnessAdapter selectedAdapter() {
        int index = harnessBox.getSelectionModel().getSelectedIndex();
        return index >= 0 && index < adapters.size() ? adapters.get(index) : null;
    }

    private final class HarnessEvents implements HarnessListener {

        public void onEvent(String method, String payloadJson) {
            String safe = ErrorText.safe(payloadJson, "(payload withheld)");
            safe = TextFormat.truncate(safe, MAX_EVENT_CHARS);
            append("event " + method + ": " + safe + "\n");
        }

        public void onError(String message) {
            Platform.runLater(new RunFailed(ErrorText.safe(message, "Harness error")));
        }

        public void onComplete(String stopReason) {
            Platform.runLater(new CompletedPosted(stopReason));
        }
    }

    private final class OutputPosted implements Runnable {

        public void run() {
            String text = log.take();
            output.setText(text);
            output.positionCaret(text.length());
        }
    }

    private final class RunFailed implements Runnable {

        private final String message;

        RunFailed(String value) {
            this.message = value;
        }

        public void run() {
            append("error: " + this.message + "\n");
            finish();
            Ui.setStatusError(status, this.message);
        }
    }

    private final class CompletedPosted implements Runnable {

        private final String reason;

        CompletedPosted(String value) {
            this.reason = value;
        }

        public void run() {
            append("completed: " + this.reason + "\n");
            finish();
            Ui.setStatusSuccess(status, "Harness run completed: " + this.reason);
        }
    }

    private final class CancelledPosted implements Runnable {
        public void run() {
            append("cancelled.\n");
            finish();
            Ui.setStatus(status, "Harness run cancelled.");
        }
    }
}
