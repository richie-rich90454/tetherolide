package com.tetherolide.ui.models;

import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.ui.components.DesignTokens;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.Ui;
import java.util.ArrayList;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.util.Callback;

/**
 * Renders the selected model as grouped definition lists and the side-by-side
 * capability comparison table for the Models view.
 */
final class ModelDetailsPanel {

    private static final int SECTION_ROWS = 9;

    private final ModelsView view;

    ModelDetailsPanel(ModelsView viewValue) {
        this.view = viewValue;
    }

    void showDetail(ModelDescriptor model) {
        view.detailArea.getChildren().clear();
        if (model == null) {
            view.detailArea.getChildren().add(new EmptyState("models", "No model selected",
                "Select a model from the catalog to inspect its capabilities."));
            return;
        }
        DefinitionList identity = new DefinitionList();
        identity.add("Identifier", view.text(model.getId()));
        identity.add("Display name", view.text(model.getDisplayName()));
        identity.add("Provider", view.text(model.getProviderId()));
        identity.add("Availability", view.text(model.getAvailabilityStatus()));
        addSection("Identity", identity.node());

        DefinitionList window = new DefinitionList();
        window.add("Context window", Long.toString(model.getContextWindow()));
        window.add("Input modalities", view.text(model.getInputModalities()));
        window.add("Output modalities", view.text(model.getOutputModalities()));
        window.add("Tokenizer", view.text(model.getTokenizerId()));
        window.add("Cache behavior", view.text(model.getCacheBehavior()));
        addSection("Context and modalities", window.node());

        DefinitionList pricing = new DefinitionList();
        pricing.add("Input price / million", view.text(model.getInputPricePerMillion()));
        pricing.add("Output price / million", view.text(model.getOutputPricePerMillion()));
        pricing.add("Pricing currency", view.text(model.getPricingCurrency()));
        addSection("Pricing", pricing.node());

        addSection("Capabilities", capabilityMatrix(model.getCapabilities()));

        ProviderAccount owner = view.accountFor(model);
        DefinitionList health = new DefinitionList();
        health.add("Provider health", ModelsView.healthLabel(view.healthFor(model)));
        health.add("Account last error", ModelsView.lastErrorLabel(owner));
        health.add("Account last success", ModelsView.lastSuccessLabel(owner));
        health.add("Account quota note", ModelsView.quotaLabel(owner));
        health.add("Account auth", ModelsView.authLabel(owner));
        addSection("Health", health.node());

        Label metadata = new Label("Metadata: " + view.text(model.getMetadataJson()));
        metadata.getStyleClass().add("text-mono");
        metadata.setWrapText(true);
        view.detailArea.getChildren().add(metadata);
    }

    private void addSection(String title, GridPane content) {
        view.detailArea.getChildren().add(Ui.heading(title));
        view.detailArea.getChildren().add(content);
    }

    private GridPane capabilityMatrix(ModelCapabilities capabilities) {
        DefinitionList list = new DefinitionList();
        list.add("Streaming", reported(capabilities, 0));
        list.add("Tools", reported(capabilities, 1));
        list.add("Structured output", reported(capabilities, 2));
        list.add("Reasoning", reported(capabilities, 3));
        list.add("Vision", reported(capabilities, 4));
        list.add("Prompt caching", reported(capabilities, 5));
        list.add("Audio", reported(capabilities, 6));
        list.add("Video", reported(capabilities, 7));
        list.add("Document", reported(capabilities, 8));
        return list.node();
    }

    /** Reports one capability as yes/no/unknown; a missing value is never "yes". */
    static String reported(ModelCapabilities capabilities, int index) {
        if (capabilities == null) {
            return "unknown";
        }
        boolean value;
        boolean known;
        switch (index) {
            case 0:
                value = capabilities.isStreaming();
                known = capabilities.isStreamingKnown();
                break;
            case 1:
                value = capabilities.isTools();
                known = capabilities.isToolsKnown();
                break;
            case 2:
                value = capabilities.isStructuredOutput();
                known = capabilities.isStructuredOutputKnown();
                break;
            case 3:
                value = capabilities.isReasoning();
                known = capabilities.isReasoningKnown();
                break;
            case 4:
                value = capabilities.isVision();
                known = capabilities.isVisionKnown();
                break;
            case 5:
                value = capabilities.isPromptCaching();
                known = capabilities.isPromptCachingKnown();
                break;
            case 6:
                value = capabilities.isAudio();
                known = capabilities.isAudioKnown();
                break;
            case 7:
                value = capabilities.isVideo();
                known = capabilities.isVideoKnown();
                break;
            case 8:
                value = capabilities.isDocument();
                known = capabilities.isDocumentKnown();
                break;
            default:
                return "unknown";
        }
        if (!known) {
            return "unknown";
        }
        return value ? "yes" : "no";
    }

    void updateComparison() {
        view.comparisonArea.getChildren().clear();
        String leftValue = view.leftChoice.getValue();
        String rightValue = view.rightChoice.getValue();
        if (leftValue == null || rightValue == null) {
            view.comparisonArea.getChildren().add(Ui.muted("Select two models to compare."));
            return;
        }
        ModelDescriptor left = view.byLabel.get(leftValue);
        ModelDescriptor right = view.byLabel.get(rightValue);
        if (left == null || right == null) {
            view.comparisonArea.getChildren().add(Ui.muted(
                "The selected models are no longer available in the catalog."));
            return;
        }
        ArrayList<ComparisonRow> rows = new ArrayList<ComparisonRow>();
        addComparison(rows, "Provider", left.getProviderId(), right.getProviderId());
        addComparison(rows, "Context window",
            Long.toString(left.getContextWindow()), Long.toString(right.getContextWindow()));
        String[] names = { "Streaming", "Tools", "Structured output", "Reasoning", "Vision",
            "Prompt caching", "Audio", "Video", "Document" };
        for (int index = 0; index < names.length; index++) {
            addComparison(rows, names[index], reported(left.getCapabilities(), index),
                reported(right.getCapabilities(), index));
        }
        addComparison(rows, "Input modalities", view.text(left.getInputModalities()),
            view.text(right.getInputModalities()));
        addComparison(rows, "Output modalities", view.text(left.getOutputModalities()),
            view.text(right.getOutputModalities()));
        addComparison(rows, "Input price / million",
            view.text(left.getInputPricePerMillion()),
            view.text(right.getInputPricePerMillion()));
        addComparison(rows, "Output price / million",
            view.text(left.getOutputPricePerMillion()),
            view.text(right.getOutputPricePerMillion()));

        TableView<ComparisonRow> table = new TableView<ComparisonRow>();
        table.setAccessibleText("Model comparison differences");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().add(column("Field", 0));
        table.getColumns().add(column("First", 1));
        table.getColumns().add(column("Second", 2));
        table.setRowFactory(new ComparisonRowFactory());
        table.getItems().addAll(rows);
        table.setPrefHeight(DesignTokens.TABLE_ROW * SECTION_ROWS
            + DesignTokens.TABLE_HEADER_HEIGHT);
        view.comparisonArea.getChildren().add(table);
    }

    private static void addComparison(ArrayList<ComparisonRow> target, String name,
                                      String left, String right) {
        target.add(new ComparisonRow(name, left, right, !left.equals(right)));
    }

    private TableColumn<ComparisonRow, String> column(String title, int field) {
        TableColumn<ComparisonRow, String> column =
            new TableColumn<ComparisonRow, String>(title);
        column.setCellValueFactory(new ComparisonCellValue(field));
        return column;
    }

    /** One compared field with both values and whether they differ. */
    static final class ComparisonRow {

        private final String field;
        private final String first;
        private final String second;
        private final boolean changed;

        ComparisonRow(String fieldValue, String firstValue, String secondValue,
                      boolean changedValue) {
            this.field = fieldValue;
            this.first = firstValue;
            this.second = secondValue;
            this.changed = changedValue;
        }

        boolean isChanged() {
            return changed;
        }

        String value(int column) {
            switch (column) {
                case 1:
                    return first;
                case 2:
                    return second;
                default:
                    return field;
            }
        }
    }

    private static final class ComparisonCellValue
            implements Callback<TableColumn.CellDataFeatures<ComparisonRow, String>,
                ObservableValue<String>> {

        private final int field;

        ComparisonCellValue(int fieldValue) {
            this.field = fieldValue;
        }

        public ObservableValue<String> call(
                TableColumn.CellDataFeatures<ComparisonRow, String> features) {
            ComparisonRow row = features.getValue();
            return new ReadOnlyStringWrapper(row == null ? "" : row.value(field));
        }
    }

    private static final class ComparisonRowFactory
            implements Callback<TableView<ComparisonRow>, TableRow<ComparisonRow>> {

        public TableRow<ComparisonRow> call(TableView<ComparisonRow> table) {
            return new ComparisonTableRow();
        }
    }

    private static final class ComparisonTableRow extends TableRow<ComparisonRow> {

        protected void updateItem(ComparisonRow item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll("diff-changed", "diff-same");
            if (empty || item == null) {
                return;
            }
            getStyleClass().add(item.isChanged() ? "diff-changed" : "diff-same");
        }
    }

    /** A two-column definition list that keeps keys and wrapped values aligned. */
    private static final class DefinitionList {

        private final GridPane grid = new GridPane();
        private int row;

        DefinitionList() {
            grid.setHgap(DesignTokens.SPACE_3);
            grid.setVgap(DesignTokens.SPACE_1);
        }

        void add(String name, String value) {
            Label key = new Label(name);
            key.getStyleClass().add("list-subtitle");
            Label body = new Label(value);
            body.getStyleClass().add("list-title");
            body.setWrapText(true);
            body.setMaxWidth(Double.MAX_VALUE);
            GridPane.setHgrow(body, Priority.ALWAYS);
            grid.add(key, 0, row);
            grid.add(body, 1, row);
            row++;
        }

        GridPane node() {
            return grid;
        }
    }
}
