package com.tetherolide.ui.usage;

import com.tetherolide.app.AppState;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.DesignTokens;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.usage.UsageAggregator;
import com.tetherolide.usage.UsageBucket;
import com.tetherolide.usage.UsageExport;
import com.tetherolide.usage.UsageRecord;
import com.tetherolide.usage.UsageSummary;
import com.tetherolide.usage.UsageTimeRange;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.Callback;

/**
 * Token accounting: a dense session metric strip, honest cache counters and
 * persisted usage breakdowns rendered as tables.
 */
public final class UsageView {

    private static final int MAX_USAGE_ROWS = 5000;
    private static final int TABLE_ROWS = 6;

    private final AppState state;
    private final ConversationRepository usageRepository;
    private final FlowPane countersFlow = new FlowPane();
    private final FlowPane cacheFlow = new FlowPane();
    private final VBox invalidationArea = new VBox(2);
    private final TableView<UsageBucket> modelTable = bucketTable("Model", "Usage by model");
    private final TableView<UsageBucket> providerTable =
        bucketTable("Provider", "Usage by provider");
    private final TableView<UsageBucket> conversationTable =
        bucketTable("Conversation", "Usage by conversation");
    private final Label usageStatus = Ui.status("");
    private final ComboBox<UsageTimeRange> rangeSelector = new ComboBox<UsageTimeRange>();
    private final Button refreshButton = Ui.button("Refresh", "ghost-button",
        new RefreshHandler());
    private final MenuItem exportCsvItem = new MenuItem("Export CSV");
    private final MenuItem exportJsonItem = new MenuItem("Export JSON");
    private final MenuButton exportMenu =
        new MenuButton("Export", null, exportCsvItem, exportJsonItem);
    private UsageSummary lastSummary;
    private UsageTimeRange pendingRange;

    public UsageView(AppState stateValue) {
        this.state = stateValue;
        this.usageRepository = new ConversationRepository(stateValue.getDatabase());
        this.rangeSelector.getItems().addAll(UsageTimeRange.values());
        this.rangeSelector.setValue(UsageTimeRange.LAST_7_DAYS);
        this.rangeSelector.setOnAction(new RangeHandler());
        this.usageStatus.setAccessibleRole(AccessibleRole.TEXT);
        this.exportMenu.getStyleClass().add("subtle-button");
        this.exportCsvItem.setOnAction(new ExportCsvHandler());
        this.exportJsonItem.setOnAction(new ExportJsonHandler());
        this.countersFlow.setHgap(DesignTokens.SPACE_6);
        this.countersFlow.setVgap(DesignTokens.SPACE_2);
        this.countersFlow.setAlignment(Pos.CENTER_LEFT);
        this.cacheFlow.setHgap(DesignTokens.SPACE_6);
        this.cacheFlow.setVgap(DesignTokens.SPACE_2);
        this.cacheFlow.setAlignment(Pos.CENTER_LEFT);
        FocusSupport.install(refreshButton, "Refresh usage metrics");
        FocusSupport.install(rangeSelector, "Usage time range");
        FocusSupport.install(exportMenu, "Export usage commands");
        refresh();
    }

    public Parent root() {
        ToolBar toolbar = new ToolBar(rangeSelector, refreshButton, exportMenu);
        toolbar.setId("usage-toolbar");

        countersFlow.setId("usage-metrics");
        cacheFlow.setId("usage-cache-metrics");
        invalidationArea.setId("usage-invalidation");

        VBox metrics = new VBox(6, Ui.heading("Session metrics"), countersFlow);
        metrics.setId("usage-metrics-section");
        VBox cache = new VBox(6, Ui.heading("Prompt cache"), cacheFlow, invalidationArea,
            Ui.muted("Server-side cache retention and the achieved hit rate are controlled "
                + "by the provider and are not guaranteed. Estimated savings count tokens "
                + "read from cache instead of being re-sent: they are token estimates, not "
                + "money, because provider pricing is not known here. Cache creation tokens "
                + "are writes to the cache, not savings."));
        cache.setId("usage-cache-section");

        VBox stored = new VBox(12,
            usageStatus,
            tableSection("Per model", modelTable),
            tableSection("Per provider", providerTable),
            tableSection("Per conversation", conversationTable));
        stored.setId("usage-stored-section");

        TitledPane note = new TitledPane("About these numbers",
            Ui.muted("Stored usage is aggregated from persisted run usage, bounded to the "
                + "newest " + MAX_USAGE_ROWS + " records. Exports contain labels and token "
                + "counters only, never prompt or completion text."));
        note.setExpanded(false);

        VBox page = new VBox();
        page.setId("usage-workspace");
        page.getStyleClass().addAll("page", "page-inner");
        page.getChildren().add(new PageHeader("Usage",
            "Token accounting and prompt-cache measurements.", toolbar));
        page.getChildren().add(metrics);
        page.getChildren().add(cache);
        page.getChildren().add(stored);
        page.getChildren().add(note);

        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setContent(page);
        return scroll;
    }

    public void refresh() {
        refreshSessionMetrics();
        loadStoredUsage();
    }

    private Node tableSection(String title, TableView<UsageBucket> table) {
        return new VBox(4, Ui.heading(title), table);
    }

    private void refreshSessionMetrics() {
        CacheMetrics metrics = state.getCacheMetrics();
        countersFlow.getChildren().clear();
        cacheFlow.getChildren().clear();
        invalidationArea.getChildren().clear();
        if (metrics.getRequests() == 0) {
            countersFlow.getChildren().add(Ui.muted("No requests recorded yet"));
            countersFlow.getChildren().add(Ui.muted(
                "Token counters update after the first provider request."));
            cacheFlow.getChildren().add(Ui.muted("No cache activity has been measured yet."));
            appendInvalidationReasons(metrics);
            return;
        }
        countersFlow.getChildren().addAll(
            tile("Requests", Long.toString(metrics.getRequests())),
            tile("Cached tokens", Long.toString(metrics.getCachedTokens())),
            tile("Uncached tokens", Long.toString(metrics.getUncachedTokens())),
            tile("Cache creation", Long.toString(metrics.getCacheCreationTokens())),
            tile("Completion tokens", Long.toString(metrics.getCompletionTokens())));
        cacheFlow.getChildren().addAll(
            tile("Cache read tokens", Long.toString(metrics.getCacheReadTokens())),
            tile("Cache creation tokens", Long.toString(metrics.getCacheCreationTokens())),
            tile("Measured hit rate", percent(metrics.hitRate())),
            tile("Estimated savings (tokens)",
                Long.toString(metrics.getEstimatedSavingsTokens())));
        appendInvalidationReasons(metrics);
    }

    private void appendInvalidationReasons(CacheMetrics metrics) {
        List<String> reasons = metrics.getLastInvalidationReasons();
        if (reasons.isEmpty()) {
            invalidationArea.getChildren().add(Ui.muted(
                "No prefix invalidation reasons reported in this session."));
            return;
        }
        invalidationArea.getChildren().add(Ui.muted("Last prefix invalidation reasons"));
        for (int index = 0; index < reasons.size(); index++) {
            invalidationArea.getChildren().add(Ui.muted("- " + reasons.get(index)));
        }
    }

    private void loadStoredUsage() {
        UsageTimeRange range = this.rangeSelector.getValue();
        if (range == null) {
            range = UsageTimeRange.ALL;
        }
        this.pendingRange = range;
        Ui.setStatus(usageStatus, "Loading " + range.getLabel().toLowerCase(Locale.ROOT)
            + " usage...");
        setTablesLoading(true);
        exportCsvItem.setDisable(true);
        exportJsonItem.setDisable(true);
        try {
            state.getExecutor().submit(new LoadUsageTask(range));
        } catch (RuntimeException error) {
            showUsageError("Could not start the usage query: " + failureText(error));
        }
    }

    private void setTablesLoading(boolean busy) {
        String message = busy ? "Loading..." : "No usage recorded in this range.";
        modelTable.setPlaceholder(Ui.muted(message));
        providerTable.setPlaceholder(Ui.muted(message));
        conversationTable.setPlaceholder(Ui.muted(message));
        if (busy) {
            modelTable.getItems().clear();
            providerTable.getItems().clear();
            conversationTable.getItems().clear();
        }
    }

    // Choosers are dialogs; they belong to the window that owns this view.
    private Window window() {
        return usageStatus.getScene() == null ? null : usageStatus.getScene().getWindow();
    }

    private static String failureText(Exception error) {
        String message = error.getMessage();
        return message == null || message.length() == 0
            ? error.getClass().getSimpleName() : message;
    }

    private void showUsageError(String message) {
        Ui.setStatusError(usageStatus, message);
        modelTable.setPlaceholder(Ui.muted("Usage could not be loaded."));
        providerTable.setPlaceholder(Ui.muted("Usage could not be loaded."));
        conversationTable.setPlaceholder(Ui.muted("Usage could not be loaded."));
        exportCsvItem.setDisable(true);
        exportJsonItem.setDisable(true);
    }

    private void applySummary(UsageSummary summary) {
        this.lastSummary = summary;
        fillTable(modelTable, summary.getByModel());
        fillTable(providerTable, summary.getByProvider());
        fillTable(conversationTable, summary.getByConversation());
        UsageBucket totals = summary.getTotals();
        Ui.setStatus(usageStatus, totals.getRequests() + " requests, "
            + totals.getTotalTokens() + " tokens, " + totals.getCachedTokens()
            + " cached, " + totals.getUncachedTokens() + " uncached, "
            + totals.getCompletionTokens() + " completion.");
        exportCsvItem.setDisable(false);
        exportJsonItem.setDisable(false);
    }

    private static void fillTable(TableView<UsageBucket> table, List<UsageBucket> buckets) {
        table.getItems().setAll(buckets);
        if (buckets.size() == 0) {
            table.setPlaceholder(Ui.muted("No usage recorded in this range."));
        }
    }

    private void export(boolean csv) {
        UsageSummary summary = this.lastSummary;
        if (summary == null) {
            Ui.setStatusError(usageStatus, "Load usage before exporting.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(csv ? "Export usage as CSV" : "Export usage as JSON");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
            csv ? "CSV files" : "JSON files", csv ? "*.csv" : "*.json"));
        File file = chooser.showSaveDialog(window());
        if (file == null) {
            return;
        }
        String content = csv ? UsageExport.toCsv(summary) : UsageExport.toJson(summary);
        try {
            state.getExecutor().submit(new WriteExportTask(file.toPath(), content, csv));
            Ui.setStatus(usageStatus, "Writing " + file.getName() + "...");
        } catch (RuntimeException error) {
            Ui.setStatusError(usageStatus, "Could not start the export: " + failureText(error));
        }
    }

    /** Formats a 0..1 ratio as one-decimal percent; clamped so bad input stays honest. */
    static String percent(double ratio) {
        double bounded = ratio;
        if (Double.isNaN(bounded) || bounded < 0.0) {
            bounded = 0.0;
        }
        if (bounded > 1.0) {
            bounded = 1.0;
        }
        return String.format(Locale.ROOT, "%.1f%%", bounded * 100.0);
    }

    private static TableView<UsageBucket> bucketTable(String nameColumn, String accessibleText) {
        TableView<UsageBucket> table = new TableView<UsageBucket>();
        table.setAccessibleText(accessibleText);
        table.setPlaceholder(Ui.muted("No usage recorded in this range."));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().add(column(nameColumn, 0, 220));
        table.getColumns().add(column("Requests", 1, 90));
        table.getColumns().add(column("Total", 2, 110));
        table.getColumns().add(column("Cached", 3, 110));
        table.getColumns().add(column("Uncached", 4, 110));
        table.getColumns().add(column("Completion", 5, 110));
        table.setPrefHeight(DesignTokens.TABLE_ROW * TABLE_ROWS
            + DesignTokens.TABLE_HEADER_HEIGHT);
        return table;
    }

    private static TableColumn<UsageBucket, String> column(String title, int field, double width) {
        TableColumn<UsageBucket, String> column =
            new TableColumn<UsageBucket, String>(title);
        column.setCellValueFactory(new BucketCellValue(field));
        column.setPrefWidth(width);
        return column;
    }

    private VBox tile(String name, String value) {
        Label number = new Label(value);
        number.getStyleClass().add("stat-value");
        number.setAccessibleText(name + ": " + value);
        Label caption = new Label(name);
        caption.getStyleClass().add("stat-label");
        return new VBox(2, number, caption);
    }

    /** Reads one column of a usage bucket for the breakdown tables. */
    private static final class BucketCellValue
            implements Callback<TableColumn.CellDataFeatures<UsageBucket, String>,
                ObservableValue<String>> {

        private final int field;

        BucketCellValue(int fieldValue) {
            this.field = fieldValue;
        }

        public ObservableValue<String> call(
                TableColumn.CellDataFeatures<UsageBucket, String> features) {
            return new ReadOnlyStringWrapper(value(features.getValue(), this.field));
        }

        private static String value(UsageBucket bucket, int field) {
            if (bucket == null) {
                return "";
            }
            switch (field) {
                case 1:
                    return Long.toString(bucket.getRequests());
                case 2:
                    return Long.toString(bucket.getTotalTokens());
                case 3:
                    return Long.toString(bucket.getCachedTokens());
                case 4:
                    return Long.toString(bucket.getUncachedTokens());
                case 5:
                    return Long.toString(bucket.getCompletionTokens());
                default:
                    return bucket.getLabel();
            }
        }
    }

    private final class RefreshHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            refresh();
        }
    }

    private final class RangeHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            loadStoredUsage();
        }
    }

    private final class ExportCsvHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            export(true);
        }
    }

    private final class ExportJsonHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            export(false);
        }
    }

    private final class LoadUsageTask implements Runnable {

        private final UsageTimeRange range;

        LoadUsageTask(UsageTimeRange rangeValue) {
            this.range = rangeValue;
        }

        public void run() {
            UsageSummary summary = null;
            String error = null;
            try {
                List<UsageRecord> records = usageRepository.usageRecords(
                    this.range.sinceMillis(System.currentTimeMillis()), MAX_USAGE_ROWS);
                summary = UsageAggregator.aggregate(records);
            } catch (RuntimeException failure) {
                error = failureText(failure);
            }
            Platform.runLater(new ApplyUsage(this.range, summary, error));
        }
    }

    private final class ApplyUsage implements Runnable {

        private final UsageTimeRange range;
        private final UsageSummary summary;
        private final String error;

        ApplyUsage(UsageTimeRange rangeValue, UsageSummary summaryValue, String errorValue) {
            this.range = rangeValue;
            this.summary = summaryValue;
            this.error = errorValue;
        }

        public void run() {
            if (this.range != pendingRange) {
                return;
            }
            if (this.error != null) {
                showUsageError("Could not load usage: " + this.error);
                return;
            }
            applySummary(this.summary);
        }
    }

    private final class WriteExportTask implements Runnable {

        private final Path path;
        private final String content;
        private final boolean csv;

        WriteExportTask(Path pathValue, String contentValue, boolean csvValue) {
            this.path = pathValue;
            this.content = contentValue;
            this.csv = csvValue;
        }

        public void run() {
            String error = null;
            try {
                Files.write(this.path, this.content.getBytes(StandardCharsets.UTF_8));
            } catch (IOException failure) {
                error = failureText(failure);
            }
            Platform.runLater(new ExportFinished(this.csv, this.path, error));
        }
    }

    private final class ExportFinished implements Runnable {

        private final boolean csv;
        private final Path path;
        private final String error;

        ExportFinished(boolean csvValue, Path pathValue, String errorValue) {
            this.csv = csvValue;
            this.path = pathValue;
            this.error = errorValue;
        }

        public void run() {
            String format = this.csv ? "CSV" : "JSON";
            if (this.error != null) {
                Ui.setStatusError(usageStatus, "Could not write " + format + ": " + this.error);
                return;
            }
            Ui.setStatusSuccess(usageStatus,
                "Exported " + format + " to " + this.path.getFileName() + ".");
        }
    }
}
