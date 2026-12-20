package com.tetherolide.ui.usage;

import com.tetherolide.app.AppState;
import com.tetherolide.cache.CacheMetrics;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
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
import java.util.List;
import java.util.Locale;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import java.util.ArrayList;

/** Token accounting: session cache counters plus persisted usage breakdowns. */
public final class UsageView {

    private static final double COMPACT_WIDTH = 900;
    private static final int MAX_USAGE_ROWS = 5000;

    private final AppState state;
    private final ConversationRepository usageRepository;
    private final VBox countersArea = new VBox(8);
    private final VBox cacheArea = new VBox(8);
    private final VBox modelArea = new VBox(8);
    private final VBox providerArea = new VBox(8);
    private final VBox conversationArea = new VBox(8);
    private final Label usageStatus = Ui.status("");
    private final ComboBox<UsageTimeRange> rangeSelector = new ComboBox<UsageTimeRange>();
    private final Button refreshButton = Ui.button("Refresh", "ghost-button",
        new RefreshHandler());
    private final Button exportCsvButton = Ui.button("Export CSV", "ghost-button",
        new ExportCsvHandler());
    private final Button exportJsonButton = Ui.button("Export JSON", "ghost-button",
        new ExportJsonHandler());
    private StackRow tilesRow;
    private StackRow cacheTilesRow;
    private double currentWidth;
    private UsageSummary lastSummary;
    private UsageTimeRange pendingRange;

    public UsageView(AppState stateValue) {
        this.state = stateValue;
        this.usageRepository = new ConversationRepository(stateValue.getDatabase());
        this.rangeSelector.getItems().addAll(UsageTimeRange.values());
        this.rangeSelector.setValue(UsageTimeRange.LAST_7_DAYS);
        this.rangeSelector.setOnAction(new RangeHandler());
        this.usageStatus.setAccessibleRole(AccessibleRole.TEXT);
        FocusSupport.install(refreshButton, "Refresh usage metrics");
        FocusSupport.install(rangeSelector, "Usage time range");
        FocusSupport.install(exportCsvButton, "Export usage as CSV");
        FocusSupport.install(exportJsonButton, "Export usage as JSON");
        refresh();
    }

    public Parent root() {
        SectionCard counters = new SectionCard("Token counters",
            "Provider-reported usage accumulated in this session", countersArea);
        SectionCard cache = new SectionCard("Cache metrics",
            "Provider-reported prompt-cache counters; retention is provider-controlled",
            cacheArea);
        VBox storedArea = new VBox(12,
            Ui.row(8, rangeSelector, refreshButton, exportCsvButton, exportJsonButton),
            usageStatus,
            new SectionCard("Per model", "Requests and tokens grouped by model", modelArea),
            new SectionCard("Per provider", "Requests and tokens grouped by provider", providerArea),
            new SectionCard("Per conversation", "Grouped by the conversation recorded on a run; "
                + "runs without one are grouped as unlinked", conversationArea));
        SectionCard stored = new SectionCard("Stored usage",
            "Aggregated from persisted run usage, bounded to the newest "
                + MAX_USAGE_ROWS + " records", storedArea);
        SectionCard note = new SectionCard("About these numbers", null,
            Ui.muted("Server-side cache retention and the achieved hit rate are controlled "
                + "by the provider and are not guaranteed. Estimated savings count tokens "
                + "read from cache instead of being re-sent: they are token estimates, not "
                + "money, because provider pricing is not known here. Cache creation tokens "
                + "are writes to the cache, not savings. Exports contain labels and token "
                + "counters only."));

        VBox page = new VBox(18);
        page.getStyleClass().addAll("page", "page-inner");
        page.setMaxWidth(1100);
        page.setPadding(new Insets(24));
        page.getChildren().add(new PageHeader("Usage",
            "Token accounting and prompt-cache measurements.",
            Ui.row(8, refreshButton)));
        page.getChildren().add(counters);
        page.getChildren().add(cache);
        page.getChildren().add(stored);
        page.getChildren().add(note);

        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setContent(page);
        scroll.widthProperty().addListener(new WidthListener());
        return scroll;
    }

    public void refresh() {
        refreshSessionMetrics();
        loadStoredUsage();
    }

    private void refreshSessionMetrics() {
        CacheMetrics metrics = state.getCacheMetrics();
        countersArea.getChildren().clear();
        cacheArea.getChildren().clear();
        if (metrics.getRequests() == 0) {
            countersArea.getChildren().add(new EmptyState("usage", "No requests recorded yet",
                "Token counters update after the first provider request."));
            cacheArea.getChildren().add(Ui.muted("No cache activity has been measured yet."));
            appendInvalidationReasons(metrics);
            return;
        }
        tilesRow = new StackRow(16,
            tile("Requests", Long.toString(metrics.getRequests())),
            tile("Cached tokens", Long.toString(metrics.getCachedTokens())),
            tile("Uncached tokens", Long.toString(metrics.getUncachedTokens())),
            tile("Cache creation", Long.toString(metrics.getCacheCreationTokens())),
            tile("Completion tokens", Long.toString(metrics.getCompletionTokens())));
        tilesRow.apply(currentWidth);
        countersArea.getChildren().add(tilesRow.node());
        cacheTilesRow = new StackRow(16,
            tile("Cache read tokens", Long.toString(metrics.getCacheReadTokens())),
            tile("Cache creation tokens", Long.toString(metrics.getCacheCreationTokens())),
            tile("Measured hit rate",
                String.format("%.1f%%", metrics.hitRate() * 100.0)),
            tile("Estimated savings (tokens)",
                Long.toString(metrics.getEstimatedSavingsTokens())));
        cacheTilesRow.apply(currentWidth);
        cacheArea.getChildren().add(cacheTilesRow.node());
        cacheArea.getChildren().add(Ui.muted("Estimated savings are tokens read from cache "
            + "instead of being re-sent, not money; pricing is unknown."));
        appendInvalidationReasons(metrics);
    }

    private void appendInvalidationReasons(CacheMetrics metrics) {
        List<String> reasons = metrics.getLastInvalidationReasons();
        if (reasons.isEmpty()) {
            cacheArea.getChildren().add(Ui.muted(
                "No prefix invalidation reasons reported in this session."));
            return;
        }
        cacheArea.getChildren().add(Ui.muted("Last prefix invalidation reasons"));
        for (int index = 0; index < reasons.size(); index++) {
            cacheArea.getChildren().add(Ui.muted("- " + reasons.get(index)));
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
        modelArea.getChildren().setAll(Ui.muted("Loading..."));
        providerArea.getChildren().setAll(Ui.muted("Loading..."));
        conversationArea.getChildren().setAll(Ui.muted("Loading..."));
        exportCsvButton.setDisable(true);
        exportJsonButton.setDisable(true);
        try {
            state.getExecutor().submit(new LoadUsageTask(range));
        } catch (RuntimeException error) {
            showUsageError("Could not start the usage query: " + failureText(error));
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
        modelArea.getChildren().setAll(Ui.muted("Usage could not be loaded."));
        providerArea.getChildren().setAll(Ui.muted("Usage could not be loaded."));
        conversationArea.getChildren().setAll(Ui.muted("Usage could not be loaded."));
        exportCsvButton.setDisable(true);
        exportJsonButton.setDisable(true);
    }

    private void applySummary(UsageSummary summary) {
        this.lastSummary = summary;
        modelArea.getChildren().setAll(breakdownTable("Model", summary.getByModel()));
        providerArea.getChildren().setAll(breakdownTable("Provider", summary.getByProvider()));
        conversationArea.getChildren().setAll(
            breakdownTable("Conversation", summary.getByConversation()));
        UsageBucket totals = summary.getTotals();
        Ui.setStatus(usageStatus, totals.getRequests() + " requests, "
            + totals.getTotalTokens() + " tokens, " + totals.getCachedTokens()
            + " cached, " + totals.getUncachedTokens() + " uncached, "
            + totals.getCompletionTokens() + " completion.");
        exportCsvButton.setDisable(false);
        exportJsonButton.setDisable(false);
    }

    private Node breakdownTable(String nameColumn, List<UsageBucket> buckets) {
        if (buckets.size() == 0) {
            return Ui.muted("No usage recorded in this range.");
        }
        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setVgap(6);
        addCell(grid, 0, 0, nameColumn, true);
        addCell(grid, 1, 0, "Requests", true);
        addCell(grid, 2, 0, "Total", true);
        addCell(grid, 3, 0, "Cached", true);
        addCell(grid, 4, 0, "Uncached", true);
        addCell(grid, 5, 0, "Completion", true);
        for (int index = 0; index < buckets.size(); index++) {
            UsageBucket bucket = buckets.get(index);
            int row = index + 1;
            addCell(grid, 0, row, bucket.getLabel(), false);
            addCell(grid, 1, row, Long.toString(bucket.getRequests()), false);
            addCell(grid, 2, row, Long.toString(bucket.getTotalTokens()), false);
            addCell(grid, 3, row, Long.toString(bucket.getCachedTokens()), false);
            addCell(grid, 4, row, Long.toString(bucket.getUncachedTokens()), false);
            addCell(grid, 5, row, Long.toString(bucket.getCompletionTokens()), false);
        }
        return grid;
    }

    private void addCell(GridPane grid, int column, int row, String text, boolean header) {
        Label label = new Label(text);
        if (header) {
            label.getStyleClass().add("stat-label");
        }
        label.setAccessibleText(text);
        grid.add(label, column, row);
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

    /**
     * True when the page is narrow enough that fixed rows must stack vertically.
     * Package-private so it can be tested without starting JavaFX.
     */
    static boolean stacked(double width) {
        return width > 0 && width < COMPACT_WIDTH;
    }

    private VBox tile(String name, String value) {
        Label number = new Label(value);
        number.getStyleClass().add("stat-value");
        number.setAccessibleText(name + ": " + value);
        Label caption = new Label(name);
        caption.getStyleClass().add("stat-label");
        return new VBox(4, number, caption);
    }

    private class WidthListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            currentWidth = newValue.doubleValue();
            if (tilesRow != null) {
                tilesRow.apply(currentWidth);
            }
            if (cacheTilesRow != null) {
                cacheTilesRow.apply(currentWidth);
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

    /** Swaps a horizontal row for a vertical stack below the compact threshold. */
    private static final class StackRow {

        private final HBox row;
        private final VBox column = new VBox();
        private final VBox host = new VBox();
        private boolean narrow;

        StackRow(double spacing, Node... children) {
            this.row = new HBox(spacing, children);
            this.column.setSpacing(spacing);
            this.host.getChildren().add(this.row);
        }

        VBox node() {
            return this.host;
        }

        void apply(double width) {
            boolean stack = stacked(width);
            if (stack == this.narrow) {
                return;
            }
            this.narrow = stack;
            if (stack) {
                ArrayList<Node> items = new ArrayList<Node>(this.row.getChildren());
                this.row.getChildren().clear();
                this.column.getChildren().setAll(items);
                this.host.getChildren().setAll(this.column);
            } else {
                ArrayList<Node> items = new ArrayList<Node>(this.column.getChildren());
                this.column.getChildren().clear();
                this.row.getChildren().setAll(items);
                this.host.getChildren().setAll(this.row);
            }
        }
    }
}
