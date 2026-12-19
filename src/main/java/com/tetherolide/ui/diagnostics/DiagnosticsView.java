package com.tetherolide.ui.diagnostics;

import com.tetherolide.app.AppState;
import com.tetherolide.diagnostics.DiagnosticsSnapshot;
import com.tetherolide.diagnostics.SelfTestChecks;
import com.tetherolide.diagnostics.SelfTestReport;
import com.tetherolide.diagnostics.SelfTestResult;
import com.tetherolide.diagnostics.SelfTestRunner;
import com.tetherolide.diagnostics.SelfTestStatus;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import java.util.ArrayList;
import java.util.List;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** Live JVM, provider, storage and error health snapshot. */
public class DiagnosticsView {

    private static final String[] STAT_NAMES = {
        "Heap used / maximum", "Process RSS", "Native memory", "Threads", "Active agents",
        "Database health", "Cache hit rate", "Uptime"
    };

    private static final String[] PROVIDER_NAMES = {
        "Provider accounts", "Discovered models", "Active streams", "Registered tools"
    };

    private final AppState state;
    private final ScrollPane root = new ScrollPane();
    private final Label heapValue = new Label("—");
    private final Label rssValue = new Label("—");
    private final Label nativeMemoryValue = new Label("—");
    private final Label threadValue = new Label("—");
    private final Label agentValue = new Label("—");
    private final Label databaseValue = new Label("—");
    private final Label cacheValue = new Label("—");
    private final Label uptimeValue = new Label("—");
    private final Label[] statValues = {
        heapValue, rssValue, nativeMemoryValue, threadValue, agentValue, databaseValue,
        cacheValue, uptimeValue
    };
    private final Label providerValue = new Label("—");
    private final Label modelValue = new Label("—");
    private final Label streamValue = new Label("—");
    private final Label toolValue = new Label("—");
    private final Label[] providerValues = { providerValue, modelValue, streamValue, toolValue };
    private final Label storageValue = new Label("—");
    private final Label pluginValue = new Label("—");
    private final Label schemaValue = new Label("—");
    private final Label encryptionValue = new Label("—");
    private final Label cachedValue = new Label("—");
    private final Label directoryValue = new Label("—");
    private final Label agentStateValue = new Label("Unknown");
    private final Label pluginStatusValue = new Label("Unknown");
    private final Label searchValue = new Label("Unknown");
    private final Label providerHealthValue = new Label("Unknown");
    private final VBox providerHealthList = new VBox(4);
    private final Label errorCountValue = new Label("—");
    private final Label lastErrorValue = new Label("—");
    private final VBox errorList = new VBox(4);
    private final Label sampleStatus = Ui.status("");
    private final Button refreshButton = Ui.button("Refresh now", "subtle-button",
        new RefreshHandler());
    private final Button selfTestButton = Ui.button("Run self-test", "subtle-button",
        new SelfTestHandler());
    private final VBox selfTestResults = new VBox(6);
    private final Label selfTestSummary = Ui.status("");
    private final java.util.concurrent.atomic.AtomicBoolean selfTestRunning =
        new java.util.concurrent.atomic.AtomicBoolean(false);
    private final Timeline timer;
    private final java.util.concurrent.atomic.AtomicBoolean sampling =
        new java.util.concurrent.atomic.AtomicBoolean(false);

    public DiagnosticsView(AppState stateValue) {
        this.state = stateValue;
        timer = new Timeline(new KeyFrame(Duration.seconds(2), new RefreshHandler()));
        timer.setCycleCount(Timeline.INDEFINITE);
        FocusSupport.install(refreshButton, "Refresh diagnostics now");
        FocusSupport.install(selfTestButton, "Run the local self-test");
        refresh();
    }

    public Parent root() {
        root.getStyleClass().add("page");
        root.setFitToWidth(true);
        root.sceneProperty().addListener(new SceneListener());

        VBox inner = new VBox(18);
        inner.getStyleClass().add("page-inner");
        inner.setMaxWidth(1100);
        inner.setPadding(new Insets(24));
        inner.getChildren().add(new PageHeader("Diagnostics",
            "Live health of this local instance", refreshButton));
        inner.getChildren().add(new SectionCard("Application health",
            "Sampled every two seconds while this environment is open.",
            tileGrid(STAT_NAMES, statValues)));
        inner.getChildren().add(new SectionCard("Providers and tools",
            "Accounts, discovered models and registered tool capacity.",
            tileGrid(PROVIDER_NAMES, providerValues)));
        inner.getChildren().add(new SectionCard("Storage and extensions",
            "Values are read from the local process and database.", detailContent()));
        inner.getChildren().add(new SectionCard("Self-test",
            "Bounded local checks; nothing leaves this device.", selfTestContent()));
        inner.getChildren().add(new SectionCard("Error history",
            "The ten most recent sanitized messages held in memory.", errorContent()));
        Label note = new Label("When supported, process RSS is read from the operating "
            + "system and cached for ten seconds; storage usage and provider counts are "
            + "also cached for up to ten seconds, so a value can lag a sample. "
            + "Every measurement stays on this device.");
        note.getStyleClass().add("footer-hint");
        note.setWrapText(true);
        inner.getChildren().add(note);
        inner.getChildren().add(sampleStatus);

        root.setContent(inner);
        return root;
    }

    private GridPane tileGrid(String[] names, Label[] values) {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        ColumnConstraints left = new ColumnConstraints();
        left.setHgrow(Priority.ALWAYS);
        ColumnConstraints right = new ColumnConstraints();
        right.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().add(left);
        grid.getColumnConstraints().add(right);
        for (int index = 0; index < values.length; index++) {
            grid.add(statTile(names[index], values[index]), index % 2, index / 2);
        }
        return grid;
    }

    private VBox statTile(String captionText, Label value) {
        value.getStyleClass().add("stat-value");
        Label caption = new Label(captionText);
        caption.getStyleClass().add("stat-label");
        VBox tile = new VBox(4, value, caption);
        tile.getStyleClass().add("card");
        return tile;
    }

    private VBox detailContent() {
        return new VBox(8,
            row("Storage usage", storageValue),
            row("Plugins registered", pluginValue),
            row("Schema versions", schemaValue),
            row("Database encryption", encryptionValue),
            row("Cached tokens", cachedValue),
            row("Data directory", directoryValue),
            row("Agent runs", agentStateValue),
            row("Plugin status", pluginStatusValue),
            row("Search index", searchValue),
            row("Provider health", providerHealthValue),
            providerHealthList);
    }

    private VBox errorContent() {
        return new VBox(8,
            row("Total errors", errorCountValue),
            row("Last error", lastErrorValue),
            errorList);
    }

    private VBox selfTestContent() {
        return new VBox(10, new HBox(10, selfTestButton), selfTestSummary, selfTestResults);
    }

    private HBox row(String captionText, Label value) {
        return new HBox(8, Ui.muted(captionText), Ui.spacer(), value);
    }

    private static String formatBytes(long value) {
        if (value <= 0L) {
            return "0 B";
        }
        if (value >= 1024L * 1024L) {
            return (value / (1024L * 1024L)) + " MiB";
        }
        return (value / 1024L) + " KiB";
    }

    private void refresh() {
        if (!sampling.compareAndSet(false, true)) {
            return;
        }
        refreshButton.setDisable(true);
        Ui.setStatus(sampleStatus, "Sampling...");
        try {
            state.getExecutor().submit(new SampleTask());
        } catch (RuntimeException error) {
            sampling.set(false);
            refreshButton.setDisable(false);
            Ui.setStatusError(sampleStatus, "Sampler busy: " + error.getMessage());
        }
    }

    private void apply(DiagnosticsSnapshot snapshot, List<String> errors) {
        heapValue.setText((snapshot.getHeapUsedBytes() / (1024 * 1024)) + " / "
            + (snapshot.getHeapMaxBytes() / (1024 * 1024)) + " MiB");
        long rssBytes = snapshot.getProcessRssEstimateBytes();
        if (rssBytes > 0L) {
            rssValue.setText((rssBytes / (1024L * 1024L)) + " MiB");
        } else {
            String reason = snapshot.getProcessRssStatus();
            rssValue.setText(reason.length() == 0 ? "Unavailable"
                : "Unavailable (" + reason + ")");
        }
        long nativeBytes = snapshot.getNativeMemoryBytes();
        if (nativeBytes > 0L) {
            nativeMemoryValue.setText(formatBytes(nativeBytes) + " (approx)");
        } else {
            String reason = snapshot.getNativeMemoryStatus();
            nativeMemoryValue.setText(reason.length() == 0 ? "Unknown"
                : "Unknown (" + reason + ")");
        }
        threadValue.setText(Integer.toString(snapshot.getThreadCount()));
        agentValue.setText(Integer.toString(snapshot.getActiveAgents()));
        databaseValue.setText(snapshot.isDatabaseHealthy() ? "Healthy" : "Unavailable");
        cacheValue.setText(String.format("%.1f%%", snapshot.getCacheHitRate() * 100.0));
        uptimeValue.setText((snapshot.getUptimeMillis() / 1000) + " s");
        providerValue.setText(Integer.toString(snapshot.getProviderAccountCount()));
        modelValue.setText(Integer.toString(snapshot.getDiscoveredModelCount()));
        streamValue.setText(Integer.toString(snapshot.getActiveStreams()));
        toolValue.setText(Integer.toString(snapshot.getRegisteredToolCount()));
        storageValue.setText(formatBytes(snapshot.getStorageBytes()));
        pluginValue.setText(Integer.toString(snapshot.getPluginCount()));
        schemaValue.setText(Integer.toString(snapshot.getSchemaVersionCount()));
        String encryption = snapshot.getDatabaseEncryptionStatus();
        encryptionValue.setText(encryption.length() == 0 ? "Unknown" : encryption);
        cachedValue.setText(Long.toString(snapshot.getCachedTokens()));
        directoryValue.setText(state.getDataDirectory().toString());
        agentStateValue.setText("queued " + countText(snapshot.getAgentQueuedCount())
            + " / running " + countText(snapshot.getAgentRunningCount())
            + " / waiting " + countText(snapshot.getAgentWaitingCount())
            + " / failed " + countText(snapshot.getAgentFailedCount()));
        pluginStatusValue.setText("registered " + countText(snapshot.getPluginRegisteredCount())
            + " / started " + countText(snapshot.getPluginStartedCount())
            + " / failed " + countText(snapshot.getPluginFailedCount()));
        searchValue.setText(searchText(snapshot));
        applyProviderHealth(snapshot);
        errorCountValue.setText(Integer.toString(snapshot.getErrorCount()));
        String lastError = snapshot.getLastError();
        lastErrorValue.setText(lastError.length() == 0 ? "None" : lastError);
        applyErrors(errors);
    }

    private String countText(int value) {
        return value < 0 ? "Unknown" : Integer.toString(value);
    }

    private String searchText(DiagnosticsSnapshot snapshot) {
        String status = snapshot.getSearchIndexStatus();
        if (status.length() == 0) {
            return "Unknown";
        }
        long documents = snapshot.getSearchDocumentCount();
        if (documents < 0L) {
            return status;
        }
        return status + " (" + documents + " documents)";
    }

    private void applyProviderHealth(DiagnosticsSnapshot snapshot) {
        providerHealthList.getChildren().clear();
        List<String> lines = snapshot.getProviderHealthLines();
        if (lines.isEmpty()) {
            String status = snapshot.getProviderHealthStatus();
            providerHealthValue.setText("unavailable".equals(status)
                ? "Unknown (no provider source)" : "No provider accounts");
            return;
        }
        providerHealthValue.setText(lines.size() + " account(s)");
        for (int index = 0; index < lines.size(); index++) {
            providerHealthList.getChildren().add(Ui.muted(lines.get(index)));
        }
    }

    private void applyErrors(List<String> errors) {
        errorList.getChildren().clear();
        if (errors.isEmpty()) {
            errorList.getChildren().add(Ui.muted("No errors recorded."));
            return;
        }
        for (int index = 0; index < errors.size(); index++) {
            errorList.getChildren().add(Ui.muted(errors.get(index)));
        }
    }

    private class RefreshHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            refresh();
        }
    }

    private void runSelfTest() {
        if (!selfTestRunning.compareAndSet(false, true)) {
            return;
        }
        selfTestButton.setDisable(true);
        selfTestResults.getChildren().clear();
        Ui.setStatus(selfTestSummary, "Running self-test...");
        try {
            state.getExecutor().submit(new SelfTestTask());
        } catch (RuntimeException error) {
            selfTestRunning.set(false);
            selfTestButton.setDisable(false);
            Ui.setStatusError(selfTestSummary, "Executor busy: " + error.getMessage());
        }
    }

    private class SelfTestHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            runSelfTest();
        }
    }

    private class SelfTestTask implements Runnable {
        public void run() {
            SelfTestReport report = null;
            String failure = null;
            try {
                List<ProviderAccount> accounts = new ArrayList<ProviderAccount>();
                if (state.getProviders() != null) {
                    accounts = state.getProviders().listAccounts();
                }
                SelfTestChecks checks = new SelfTestChecks(state.getDatabase(),
                    state.getDataDirectory(), state.getDataDirectory().resolve("plugins"),
                    accounts);
                SelfTestRunner runner = new SelfTestRunner();
                checks.addTo(runner);
                report = runner.run();
            } catch (Exception error) {
                failure = error.getMessage();
                if (failure == null) {
                    failure = error.toString();
                }
            }
            if (report != null) {
                javafx.application.Platform.runLater(new ApplySelfTest(report));
            } else {
                javafx.application.Platform.runLater(new SelfTestFailed(failure));
            }
        }
    }

    private class SelfTestFailed implements Runnable {
        private final String message;

        SelfTestFailed(String value) {
            this.message = value;
        }

        public void run() {
            selfTestRunning.set(false);
            selfTestButton.setDisable(false);
            Ui.setStatusError(selfTestSummary, "Self-test failed: " + this.message);
        }
    }

    private class ApplySelfTest implements Runnable {
        private final SelfTestReport report;

        ApplySelfTest(SelfTestReport value) {
            this.report = value;
        }

        public void run() {
            selfTestRunning.set(false);
            selfTestButton.setDisable(false);
            selfTestResults.getChildren().clear();
            List<SelfTestResult> results = report.getResults();
            for (int index = 0; index < results.size(); index++) {
                SelfTestResult result = results.get(index);
                Label line = new Label(resultText(result));
                line.setWrapText(true);
                line.getStyleClass().add("label-muted");
                if (result.getStatus() == SelfTestStatus.FAIL) {
                    line.getStyleClass().add("status-error");
                } else if (result.getStatus() == SelfTestStatus.PASS) {
                    line.getStyleClass().add("status-success");
                }
                selfTestResults.getChildren().add(line);
            }
            SelfTestStatus overall = report.getOverallStatus();
            if (overall == SelfTestStatus.FAIL) {
                Ui.setStatusError(selfTestSummary, report.getSummary());
            } else if (overall == SelfTestStatus.PASS) {
                Ui.setStatusSuccess(selfTestSummary, report.getSummary());
            } else {
                Ui.setStatus(selfTestSummary, report.getSummary());
            }
        }

        private String resultText(SelfTestResult result) {
            return result.getStatus().name() + "  " + result.getName() + " - "
                + result.getMessage() + " (" + result.getElapsedMillis() + " ms)";
        }
    }

    private class SampleTask implements Runnable {
        public void run() {
            DiagnosticsSnapshot snapshot = null;
            List<String> errors = new ArrayList<String>();
            try {
                snapshot = state.getDiagnostics().sample();
                errors = state.getDiagnostics().recentErrors();
            } catch (Exception error) {
                String message = error.getMessage();
                javafx.application.Platform.runLater(new SampleFailed(
                    message == null ? error.toString() : message));
            } finally {
                sampling.set(false);
            }
            if (snapshot != null) {
                javafx.application.Platform.runLater(new ApplySnapshot(snapshot, errors));
            }
        }
    }

    private class SampleFailed implements Runnable {
        private final String message;

        SampleFailed(String value) {
            this.message = value;
        }

        public void run() {
            refreshButton.setDisable(false);
            Ui.setStatusError(sampleStatus, "Sample failed: " + this.message);
        }
    }

    private class ApplySnapshot implements Runnable {
        private final DiagnosticsSnapshot snapshot;
        private final List<String> errors;

        ApplySnapshot(DiagnosticsSnapshot snapshotValue, List<String> errorValues) {
            this.snapshot = snapshotValue;
            this.errors = errorValues;
        }

        public void run() {
            refreshButton.setDisable(false);
            if (snapshot != null) {
                apply(snapshot, errors);
                Ui.setStatusSuccess(sampleStatus, "Sample updated.");
            }
        }
    }

    // MainShell keeps views in a cache, so the timer only runs while this view is mounted.
    private class SceneListener implements ChangeListener<Scene> {
        public void changed(ObservableValue<? extends Scene> source, Scene oldScene,
                            Scene newScene) {
            if (newScene == null) {
                timer.stop();
            } else {
                refresh();
                timer.play();
            }
        }
    }
}
