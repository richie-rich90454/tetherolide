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
import com.tetherolide.ui.components.TextFormat;
import com.tetherolide.ui.components.Ui;
import java.util.ArrayList;
import java.util.List;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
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
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Callback;
import javafx.util.Duration;

/** Live JVM, provider, storage and error health snapshot. */
public class DiagnosticsView {

    private static final int MAX_PROVIDER_LINES = 6;
    private static final int MAX_ERRORS = 10;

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
    private final Label providerValue = new Label("—");
    private final Label modelValue = new Label("—");
    private final Label streamValue = new Label("—");
    private final Label toolValue = new Label("—");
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
    private final VBox providerHealthList = new VBox(2);
    private final Label errorCountValue = new Label("—");
    private final Label lastErrorValue = new Label("—");
    private final Label freshness = Ui.metadata("Not sampled yet");
    private final Button refreshButton = Ui.button("Refresh now", "subtle-button",
        new RefreshHandler());
    private final Button selfTestButton = Ui.button("Run self-test", "subtle-button",
        new SelfTestHandler());
    private final TableView<SelfTestResult> selfTestTable = new TableView<SelfTestResult>();
    private final ObservableList<SelfTestResult> selfTestRows =
        FXCollections.observableArrayList();
    private final Label selfTestSummary = Ui.status("");
    private final ListView<String> errorList = new ListView<String>();
    private final ObservableList<String> errorRows = FXCollections.observableArrayList();
    private final java.util.concurrent.atomic.AtomicBoolean selfTestRunning =
        new java.util.concurrent.atomic.AtomicBoolean(false);
    private final Timeline timer;
    private final java.util.concurrent.atomic.AtomicBoolean sampling =
        new java.util.concurrent.atomic.AtomicBoolean(false);

    public DiagnosticsView(AppState stateValue) {
        this.state = stateValue;
        timer = new Timeline(new KeyFrame(Duration.seconds(2), new RefreshHandler()));
        timer.setCycleCount(Timeline.INDEFINITE);
        this.configureSelfTestTable();
        this.errorList.setItems(errorRows);
        this.errorList.setAccessibleText("Recent sanitized error messages");
        this.errorList.setPlaceholder(Ui.muted("No errors recorded."));
        FocusSupport.install(refreshButton, "Refresh diagnostics now");
        FocusSupport.install(selfTestButton, "Run the local self-test");
        refresh();
    }

    public Parent root() {
        root.getStyleClass().add("page");
        root.setFitToWidth(true);
        root.sceneProperty().addListener(new SceneListener());

        VBox inner = new VBox();
        inner.getStyleClass().add("page-inner");
        inner.setId("diagnostics-page");
        inner.getChildren().add(new PageHeader("Diagnostics",
            "Live health of this local instance", new HBox(8, refreshButton, freshness)));
        inner.getChildren().add(metricsPanel());
        inner.getChildren().add(section("Self-test",
            "Bounded local checks; nothing leaves this device.", selfTestContent()));
        inner.getChildren().add(section("Error history",
            "The ten most recent sanitized messages held in memory.", errorList));

        Label note = new Label("When supported, process RSS is read from the operating "
            + "system and cached for ten seconds; storage usage and provider counts are "
            + "also cached for up to ten seconds, so a value can lag a sample. "
            + "Every measurement stays on this device.");
        note.getStyleClass().add("footer-hint");
        note.setWrapText(true);
        inner.getChildren().add(note);

        root.setContent(inner);
        return root;
    }

    private VBox section(String title, String hint, Node content) {
        VBox box = new VBox(8);
        box.getStyleClass().add("diagnostics-section");
        box.getChildren().add(Ui.heading(title));
        if (hint != null && hint.length() > 0) {
            box.getChildren().add(Ui.metadata(hint));
        }
        box.getChildren().add(content);
        return box;
    }

    private FlowPane metricsPanel() {
        FlowPane groups = new FlowPane();
        groups.getStyleClass().add("metrics-groups");
        groups.setHgap(32);
        groups.setVgap(16);
        groups.getChildren().add(metricGroup("Memory and process",
            new String[] {"Heap used / maximum", "Process RSS", "Native memory",
                "Threads", "Uptime"},
            new Label[] {heapValue, rssValue, nativeMemoryValue, threadValue, uptimeValue}));
        groups.getChildren().add(metricGroup("Agents and streams",
            new String[] {"Active agents", "Active streams", "Agent runs"},
            new Label[] {agentValue, streamValue, agentStateValue}));
        groups.getChildren().add(metricGroup("Data and storage",
            new String[] {"Database health", "Storage usage", "Schema versions",
                "Database encryption", "Search index", "Data directory"},
            new Label[] {databaseValue, storageValue, schemaValue, encryptionValue,
                searchValue, directoryValue}));
        VBox providers = metricGroup("Providers and extensions",
            new String[] {"Provider health", "Provider accounts", "Discovered models",
                "Registered tools", "Plugins", "Plugin status", "Cached tokens",
                "Cache hit rate"},
            new Label[] {providerHealthValue, providerValue, modelValue, toolValue,
                pluginValue, pluginStatusValue, cachedValue, cacheValue});
        providers.getChildren().add(providerHealthList);
        groups.getChildren().add(providers);
        return groups;
    }

    private VBox metricGroup(String title, String[] captions, Label[] values) {
        VBox group = new VBox(4);
        group.getStyleClass().add("metric-group");
        Label heading = new Label(title);
        heading.getStyleClass().add("metric-group-title");
        group.getChildren().add(heading);
        for (int index = 0; index < values.length; index++) {
            group.getChildren().add(metricRow(captions[index], values[index]));
        }
        return group;
    }

    private HBox metricRow(String captionText, Label value) {
        Label caption = new Label(captionText);
        caption.getStyleClass().add("metric-caption");
        caption.setWrapText(true);
        caption.setMinWidth(0);
        caption.setPrefWidth(150);
        value.getStyleClass().add("metric-value");
        value.setWrapText(true);
        value.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(value, Priority.ALWAYS);
        HBox row = new HBox(8, caption, value);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private void configureSelfTestTable() {
        selfTestTable.setItems(selfTestRows);
        selfTestTable.setAccessibleText("Self-test results");
        selfTestTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        selfTestTable.setPlaceholder(Ui.muted("No self-test has run."));
        TableColumn<SelfTestResult, String> statusColumn = resultColumn("Status", 1, 80);
        statusColumn.setCellFactory(new StatusCellFactory());
        selfTestTable.getColumns().add(resultColumn("Check", 0, 220));
        selfTestTable.getColumns().add(statusColumn);
        selfTestTable.getColumns().add(resultColumn("Elapsed", 2, 80));
        selfTestTable.getColumns().add(resultColumn("Detail", 3, 320));
    }

    private TableColumn<SelfTestResult, String> resultColumn(String title, final int field,
            double width) {
        TableColumn<SelfTestResult, String> column =
            new TableColumn<SelfTestResult, String>(title);
        column.setPrefWidth(width);
        column.setSortable(false);
        column.setCellValueFactory(new Callback<
                TableColumn.CellDataFeatures<SelfTestResult, String>,
                ObservableValue<String>>() {
            public ObservableValue<String> call(
                    TableColumn.CellDataFeatures<SelfTestResult, String> cell) {
                SelfTestResult result = cell.getValue();
                String value;
                if (field == 0) {
                    value = result.getName();
                } else if (field == 1) {
                    value = result.getStatus().name();
                } else if (field == 2) {
                    value = result.getElapsedMillis() + " ms";
                } else {
                    value = result.getMessage();
                }
                return new ReadOnlyStringWrapper(value);
            }
        });
        return column;
    }

    private VBox selfTestContent() {
        VBox box = new VBox(8);
        box.getChildren().addAll(new HBox(10, selfTestButton), selfTestSummary,
            selfTestTable);
        return box;
    }

    static String formatBytes(long value) {
        if (value <= 0L) {
            return "0 B";
        }
        if (value >= 1024L * 1024L) {
            return (value / (1024L * 1024L)) + " MiB";
        }
        return (value / 1024L) + " KiB";
    }

    static String countText(int value) {
        return value < 0 ? "Unknown" : Integer.toString(value);
    }

    /** Keeps a list to its first entries; the remainder is summarised by the caller. */
    static List<String> boundedLines(List<String> lines, int max) {
        ArrayList<String> bounded = new ArrayList<String>();
        if (lines == null) {
            return bounded;
        }
        int limit = max < 0 ? lines.size() : Math.min(max, lines.size());
        for (int index = 0; index < limit; index++) {
            bounded.add(lines.get(index));
        }
        return bounded;
    }

    static String statusTone(SelfTestStatus status) {
        if (status == SelfTestStatus.FAIL) {
            return "metric-error";
        }
        if (status == SelfTestStatus.PASS) {
            return "metric-ok";
        }
        return "metric-warn";
    }

    private static void setTone(Label label, String tone) {
        label.getStyleClass().removeAll("metric-ok", "metric-warn", "metric-error");
        if (tone != null && tone.length() > 0) {
            label.getStyleClass().add(tone);
        }
    }

    private void refresh() {
        if (!sampling.compareAndSet(false, true)) {
            return;
        }
        refreshButton.setDisable(true);
        try {
            state.getExecutor().submit(new SampleTask());
        } catch (RuntimeException error) {
            sampling.set(false);
            refreshButton.setDisable(false);
            showFreshnessError("Sampler busy: " + error.getMessage());
        }
    }

    private void markFresh() {
        freshness.getStyleClass().remove("status-error");
        freshness.setText("Updated " + TextFormat.time(System.currentTimeMillis()));
    }

    private void showFreshnessError(String message) {
        freshness.setText(message);
        if (!freshness.getStyleClass().contains("status-error")) {
            freshness.getStyleClass().add("status-error");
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
        setTone(databaseValue, snapshot.isDatabaseHealthy() ? "metric-ok" : "metric-error");
        cacheValue.setText(TextFormat.percent(snapshot.getCacheHitRate()));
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
        setTone(pluginStatusValue, snapshot.getPluginFailedCount() > 0
            ? "metric-warn" : "");
        searchValue.setText(searchText(snapshot));
        setTone(searchValue, snapshot.getSearchIndexStatus().length() == 0
            ? "metric-warn" : "");
        applyProviderHealth(snapshot);
        errorCountValue.setText(Integer.toString(snapshot.getErrorCount()));
        String lastError = snapshot.getLastError();
        lastErrorValue.setText(lastError.length() == 0 ? "None" : lastError);
        applyErrors(errors);
        markFresh();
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
            setTone(providerHealthValue, "unavailable".equals(status)
                ? "metric-warn" : "");
            return;
        }
        providerHealthValue.setText(lines.size() + " account(s)");
        setTone(providerHealthValue, "metric-ok");
        List<String> shown = boundedLines(lines, MAX_PROVIDER_LINES);
        for (int index = 0; index < shown.size(); index++) {
            providerHealthList.getChildren().add(Ui.muted(shown.get(index)));
        }
        if (lines.size() > MAX_PROVIDER_LINES) {
            providerHealthList.getChildren().add(Ui.muted(
                "+" + (lines.size() - MAX_PROVIDER_LINES) + " more account(s)"));
        }
    }

    private void applyErrors(List<String> errors) {
        errorRows.clear();
        List<String> bounded = boundedLines(errors, MAX_ERRORS);
        for (int index = 0; index < bounded.size(); index++) {
            errorRows.add(bounded.get(index));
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
        selfTestRows.clear();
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
            selfTestRows.clear();
            List<SelfTestResult> results = report.getResults();
            for (int index = 0; index < results.size(); index++) {
                selfTestRows.add(results.get(index));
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
            showFreshnessError("Sample failed: " + this.message);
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
            }
        }
    }

    private final class StatusCell
            extends TableCell<SelfTestResult, String> {

        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll("metric-ok", "metric-warn", "metric-error");
            if (empty || item == null) {
                setText(null);
                return;
            }
            setText(item);
            SelfTestResult result = getTableRow() == null ? null : getTableRow().getItem();
            if (result != null) {
                String tone = statusTone(result.getStatus());
                if (tone.length() > 0) {
                    getStyleClass().add(tone);
                }
            }
        }
    }

    private final class StatusCellFactory implements Callback<TableColumn<SelfTestResult, String>,
            TableCell<SelfTestResult, String>> {

        public TableCell<SelfTestResult, String> call(
                TableColumn<SelfTestResult, String> column) {
            return new StatusCell();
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
