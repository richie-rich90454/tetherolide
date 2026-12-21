package com.tetherolide.ui.models;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.lab.ComparisonCost;
import com.tetherolide.lab.ComparisonDiff;
import com.tetherolide.lab.ComparisonRequest;
import com.tetherolide.lab.ComparisonResult;
import com.tetherolide.lab.ComparisonSide;
import com.tetherolide.lab.PromptPreset;
import com.tetherolide.lab.SideResult;
import com.tetherolide.ui.components.DesignTokens;
import com.tetherolide.ui.components.Ui;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Callback;

/**
 * Comparison behavior for the Models workspace: request building, result
 * rendering, prompt presets and the stored-history area.
 */
final class ModelComparisonController {

    private static final int MAX_DIFF_ROWS = 200;

    private final ModelsView view;

    ModelComparisonController(ModelsView viewValue) {
        this.view = viewValue;
    }

    ScrollPane comparisonScroll() {
        VBox content = new VBox(12, comparisonContent(), view.resultArea, view.storedArea);
        ScrollPane scroll = new ScrollPane(content);
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        return scroll;
    }

    private VBox comparisonContent() {
        VBox leftBox = new VBox(4, view.fieldLabel("First account", view.leftAccountChoice),
            view.leftAccountChoice, view.fieldLabel("First model", view.leftChoice),
            view.leftChoice);
        VBox rightBox = new VBox(4, view.fieldLabel("Second account", view.rightAccountChoice),
            view.rightAccountChoice, view.fieldLabel("Second model", view.rightChoice),
            view.rightChoice);
        HBox.setHgrow(leftBox, Priority.ALWAYS);
        HBox.setHgrow(rightBox, Priority.ALWAYS);
        StackRow choices = view.row(16, leftBox, rightBox);

        VBox promptBox = new VBox(4, view.fieldLabel("Prompt", view.prompt), view.prompt);
        StackRow presetRow = view.row(8, view.presetChoice, view.presetName,
            view.savePresetButton);
        VBox presetBox = new VBox(4, view.fieldLabel("Prompt presets", view.presetChoice),
            presetRow.node());
        StackRow actions = view.row(8, view.compareButton, view.exportMarkdownButton,
            view.exportJsonButton,
            Ui.button("Clear results", "ghost-button", view.tasks.new ClearResultsHandler()));
        return new VBox(12, choices.node(), promptBox, presetBox, actions.node(),
            view.comparisonArea);
    }

    ComparisonRequest buildRequest() {
        ProviderAccount firstAccount = view.selectedAccount(ModelsView.FIRST);
        ProviderAccount secondAccount = view.selectedAccount(ModelsView.SECOND);
        ModelDescriptor firstModel = view.selectedModel(ModelsView.FIRST);
        ModelDescriptor secondModel = view.selectedModel(ModelsView.SECOND);
        String promptText = view.prompt.getText();
        if (firstAccount == null || secondAccount == null) {
            Ui.setStatus(view.status, "Choose an account for each side first.");
            // why: a comparison needs an account on both sides.
            return null;
        }
        if (firstModel == null || secondModel == null) {
            Ui.setStatus(view.status, "Choose a model for each side first.");
            // why: a comparison needs a model on both sides.
            return null;
        }
        if (promptText == null || promptText.trim().length() == 0) {
            Ui.setStatus(view.status, "Enter a prompt first.");
            // why: a comparison needs a prompt.
            return null;
        }
        ComparisonSide firstSide = new ComparisonSide(firstAccount, firstModel.getId());
        ComparisonSide secondSide = new ComparisonSide(secondAccount, secondModel.getId());
        return new ComparisonRequest(firstSide, secondSide, promptText);
    }

    void showResult(ComparisonResult result, ModelDescriptor firstModel,
                    ModelDescriptor secondModel) {
        view.resultArea.getChildren().clear();
        SideResult first = result.getFirst();
        SideResult second = result.getSecond();

        view.resultArea.getChildren().add(columnHeader("First", first));
        view.resultArea.getChildren().add(columnHeader("Second", second));

        TableView<MetricRow> metrics = metricTable();
        metrics.getItems().addAll(
            new MetricRow("Latency", first.getLatencyMillis() + " ms",
                second.getLatencyMillis() + " ms"),
            new MetricRow("Prompt tokens", Long.toString(promptTokens(first)),
                Long.toString(promptTokens(second))),
            new MetricRow("Completion tokens", Long.toString(completionTokens(first)),
                Long.toString(completionTokens(second))),
            new MetricRow("Total tokens", Long.toString(totalTokens(first)),
                Long.toString(totalTokens(second))),
            new MetricRow("Cached tokens", Long.toString(cachedTokens(first)),
                Long.toString(cachedTokens(second))),
            new MetricRow("Finish reason", view.text(first.getFinishReason()),
                view.text(second.getFinishReason())),
            new MetricRow("Estimated cost",
                ComparisonCost.estimate(firstModel, first.getUsage()).getLabel(),
                ComparisonCost.estimate(secondModel, second.getUsage()).getLabel()));
        if (first.getError().length() > 0 || second.getError().length() > 0) {
            metrics.getItems().add(new MetricRow("Error", view.text(first.getError()),
                view.text(second.getError())));
        }
        view.resultArea.getChildren().add(metrics);

        ArrayList<ComparisonDiff.DiffLine> lines = new ArrayList<ComparisonDiff.DiffLine>();
        lines.addAll(ComparisonDiff.diff(first.getOutput(), second.getOutput()));
        TableView<ComparisonDiff.DiffLine> diff = diffTable();
        int shown = Math.min(lines.size(), MAX_DIFF_ROWS);
        for (int index = 0; index < shown; index++) {
            diff.getItems().add(lines.get(index));
        }
        view.resultArea.getChildren().add(diff);
        if (lines.size() > shown) {
            view.resultArea.getChildren().add(
                Ui.muted("Diff truncated after " + MAX_DIFF_ROWS + " lines."));
        }
    }

    private TableView<MetricRow> metricTable() {
        TableView<MetricRow> table = new TableView<MetricRow>();
        table.setAccessibleText("Comparison metrics");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().add(metricColumn("Metric", 0));
        table.getColumns().add(metricColumn("First", 1));
        table.getColumns().add(metricColumn("Second", 2));
        table.setPrefHeight(DesignTokens.TABLE_ROW * ModelsView.TABLE_ROWS
            + DesignTokens.TABLE_HEADER_HEIGHT);
        return table;
    }

    private TableView<ComparisonDiff.DiffLine> diffTable() {
        TableView<ComparisonDiff.DiffLine> table = new TableView<ComparisonDiff.DiffLine>();
        table.setAccessibleText("Comparison output diff");
        table.setPlaceholder(Ui.muted("No output to compare."));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().add(diffColumn("First output", false));
        table.getColumns().add(diffColumn("Second output", true));
        table.setRowFactory(new DiffRowFactory());
        table.setPrefHeight(DesignTokens.TABLE_ROW * ModelsView.TABLE_ROWS
            + DesignTokens.TABLE_HEADER_HEIGHT);
        return table;
    }

    private Label columnHeader(String title, SideResult side) {
        Label heading = new Label(title + " - " + view.text(side.getProviderId())
            + " / " + view.text(side.getModelId()));
        heading.getStyleClass().add("card-title");
        heading.setWrapText(true);
        return heading;
    }

    static long promptTokens(SideResult side) {
        return side.getUsage() == null ? 0L : side.getUsage().getPromptTokens();
    }

    static long completionTokens(SideResult side) {
        return side.getUsage() == null ? 0L : side.getUsage().getCompletionTokens();
    }

    static long cachedTokens(SideResult side) {
        return side.getUsage() == null ? 0L : side.getUsage().getCachedTokens();
    }

    static long totalTokens(SideResult side) {
        return side.getUsage() == null ? 0L : side.getUsage().getTotalTokens();
    }

    private TableColumn<MetricRow, String> metricColumn(String title, int field) {
        TableColumn<MetricRow, String> column =
            new TableColumn<MetricRow, String>(title);
        column.setCellValueFactory(new MetricCellValue(field));
        return column;
    }

    private TableColumn<ComparisonDiff.DiffLine, String> diffColumn(String title,
                                                                    boolean right) {
        TableColumn<ComparisonDiff.DiffLine, String> column =
            new TableColumn<ComparisonDiff.DiffLine, String>(title);
        column.setCellValueFactory(new DiffCellValue(right));
        return column;
    }

    void applyPresets(List<PromptPreset> loaded) {
        view.presets.clear();
        for (int index = 0; index < loaded.size(); index++) {
            view.presets.add(loaded.get(index));
        }
        view.presetNames.clear();
        for (int index = 0; index < view.presets.size(); index++) {
            view.presetNames.add(view.presets.get(index).getName());
        }
    }

    /** One comparison metric: a name and both sides' values. */
    static final class MetricRow {

        private final String name;
        private final String first;
        private final String second;

        MetricRow(String nameValue, String firstValue, String secondValue) {
            this.name = nameValue;
            this.first = firstValue;
            this.second = secondValue;
        }

        String value(int field) {
            switch (field) {
                case 1:
                    return first;
                case 2:
                    return second;
                default:
                    return name;
            }
        }
    }

    /** Reads one column of a comparison metric row. */
    private static final class MetricCellValue
            implements Callback<TableColumn.CellDataFeatures<MetricRow, String>,
                ObservableValue<String>> {

        private final int field;

        MetricCellValue(int fieldValue) {
            this.field = fieldValue;
        }

        public ObservableValue<String> call(
                TableColumn.CellDataFeatures<MetricRow, String> features) {
            MetricRow row = features.getValue();
            return new ReadOnlyStringWrapper(row == null ? "" : row.value(field));
        }
    }

    /** Reads one side of a diff line. */
    private static final class DiffCellValue
            implements Callback<TableColumn.CellDataFeatures<ComparisonDiff.DiffLine, String>,
                ObservableValue<String>> {

        private final boolean right;

        DiffCellValue(boolean rightValue) {
            this.right = rightValue;
        }

        public ObservableValue<String> call(
                TableColumn.CellDataFeatures<ComparisonDiff.DiffLine, String> features) {
            ComparisonDiff.DiffLine line = features.getValue();
            if (line == null) {
                return new ReadOnlyStringWrapper("");
            }
            return new ReadOnlyStringWrapper(right ? line.getRightText() : line.getLeftText());
        }
    }

    /** Builds diff rows that carry the changed/same highlight class. */
    private static final class DiffRowFactory
            implements Callback<TableView<ComparisonDiff.DiffLine>,
                TableRow<ComparisonDiff.DiffLine>> {

        public TableRow<ComparisonDiff.DiffLine> call(
                TableView<ComparisonDiff.DiffLine> table) {
            return new DiffRow();
        }
    }

    private static final class DiffRow extends TableRow<ComparisonDiff.DiffLine> {

        protected void updateItem(ComparisonDiff.DiffLine item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll("diff-changed", "diff-same");
            if (empty || item == null) {
                return;
            }
            getStyleClass().add(item.isChanged() ? "diff-changed" : "diff-same");
        }
    }
}
