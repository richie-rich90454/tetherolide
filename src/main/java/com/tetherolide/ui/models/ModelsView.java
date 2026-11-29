package com.tetherolide.ui.models;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Callback;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ModelsView {

    private final AppState state;
    private final TextField filter = new TextField();
    private final ObservableList<ModelDescriptor> models = FXCollections.observableArrayList();
    private final ListView<ModelDescriptor> list = new ListView<ModelDescriptor>(models);
    private final VBox listArea = new VBox(8);
    private final VBox detailArea = new VBox(8);
    private final VBox comparisonArea = new VBox(8);
    private final ObservableList<String> leftOptions = FXCollections.observableArrayList();
    private final ObservableList<String> rightOptions = FXCollections.observableArrayList();
    private final ComboBox<String> leftChoice = new ComboBox<String>(leftOptions);
    private final ComboBox<String> rightChoice = new ComboBox<String>(rightOptions);
    private final Map<String, ModelDescriptor> byLabel = new HashMap<String, ModelDescriptor>();

    public ModelsView(AppState stateValue) {
        this.state = stateValue;
        filter.getStyleClass().add("text-field");
        filter.setPromptText("Filter model identifiers");
        filter.textProperty().addListener(new FilterListener());
        list.setCellFactory(new ModelCellFactory());
        list.getSelectionModel().selectedItemProperty().addListener(new DetailListener());
        leftChoice.getStyleClass().add("combo-box");
        rightChoice.getStyleClass().add("combo-box");
        leftChoice.setPromptText("First model");
        rightChoice.setPromptText("Second model");
        leftChoice.valueProperty().addListener(new ComparisonListener());
        rightChoice.valueProperty().addListener(new ComparisonListener());
        refresh();
    }

    public Parent root() {
        VBox catalogContent = new VBox(10, filter, listArea);
        VBox.setVgrow(listArea, Priority.ALWAYS);
        SectionCard catalog = new SectionCard("Discovered models",
            "Grouped by provider account; filter by identifier", catalogContent);
        SectionCard details = new SectionCard("Model details",
            "Capabilities reported by discovery", detailArea);
        SectionCard compare = new SectionCard("Compare models",
            "Choose two models to see their reported differences", comparisonContent());

        VBox page = new VBox(18);
        page.getStyleClass().addAll("page", "page-inner");
        page.setMaxWidth(1100);
        page.setPadding(new Insets(24));
        page.getChildren().add(new PageHeader("Models",
            "Inspect discovered models and compare their capabilities.", null));
        page.getChildren().add(catalog);
        page.getChildren().add(details);
        page.getChildren().add(compare);

        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setContent(page);
        return scroll;
    }

    private VBox comparisonContent() {
        VBox leftBox = new VBox(4, Ui.muted("First"), leftChoice);
        VBox rightBox = new VBox(4, Ui.muted("Second"), rightChoice);
        HBox choices = new HBox(16, leftBox, rightBox);
        return new VBox(10, choices, comparisonArea);
    }

    private void refresh() {
        models.clear();
        byLabel.clear();
        leftOptions.clear();
        rightOptions.clear();
        List<ProviderAccount> accounts = state.getProviders().listAccounts();
        String query = filter.getText();
        if (query == null) {
            query = "";
        }
        query = query.toLowerCase();
        for (int index = 0; index < accounts.size(); index++) {
            ProviderAccount account = accounts.get(index);
            List<ModelDescriptor> found = state.getProviders().models(account.getId());
            for (int modelIndex = 0; modelIndex < found.size(); modelIndex++) {
                ModelDescriptor model = found.get(modelIndex);
                String label = label(model);
                byLabel.put(label, model);
                if (query.length() == 0 || model.getId().toLowerCase().contains(query)) {
                    models.add(model);
                    leftOptions.add(label);
                    rightOptions.add(label);
                }
            }
        }
        listArea.getChildren().clear();
        if (models.size() == 0) {
            listArea.getChildren().add(new EmptyState("models", "No models discovered",
                "Add a provider account and run discovery to populate the catalog."));
        } else {
            listArea.getChildren().add(list);
        }
        showDetail(list.getSelectionModel().getSelectedItem());
        updateComparison();
    }

    private String label(ModelDescriptor model) {
        return model.getProviderId() + " / " + model.getId();
    }

    private String text(String raw) {
        if (raw == null || raw.length() == 0) {
            return "unknown";
        }
        return raw;
    }

    private String yesNo(boolean flag) {
        if (flag) {
            return "yes";
        }
        return "no";
    }

    private HBox value(String name, String content) {
        Label key = new Label(name + ":");
        key.getStyleClass().add("list-subtitle");
        Label body = new Label(content);
        body.getStyleClass().add("list-title");
        body.setWrapText(true);
        HBox.setHgrow(body, Priority.ALWAYS);
        return new HBox(10, key, body);
    }

    private void showDetail(ModelDescriptor model) {
        detailArea.getChildren().clear();
        if (model == null) {
            detailArea.getChildren().add(new EmptyState("models", "No model selected",
                "Select a model from the catalog to inspect its capabilities."));
            return;
        }
        ModelCapabilities capabilities = model.getCapabilities();
        detailArea.getChildren().add(value("Identifier", text(model.getId())));
        detailArea.getChildren().add(value("Display name", text(model.getDisplayName())));
        detailArea.getChildren().add(value("Provider", text(model.getProviderId())));
        detailArea.getChildren().add(value("Context window",
            Long.toString(model.getContextWindow())));
        detailArea.getChildren().add(value("Streaming", yesNo(capabilities.isStreaming())));
        detailArea.getChildren().add(value("Tools", yesNo(capabilities.isTools())));
        detailArea.getChildren().add(value("Structured output",
            yesNo(capabilities.isStructuredOutput())));
        detailArea.getChildren().add(value("Reasoning", yesNo(capabilities.isReasoning())));
        detailArea.getChildren().add(value("Vision", yesNo(capabilities.isVision())));
        detailArea.getChildren().add(value("Prompt caching",
            yesNo(capabilities.isPromptCaching())));
        Label metadata = Ui.muted("Metadata: " + text(model.getMetadataJson()));
        metadata.setWrapText(true);
        detailArea.getChildren().add(metadata);
    }

    private void updateComparison() {
        comparisonArea.getChildren().clear();
        String leftValue = leftChoice.getValue();
        String rightValue = rightChoice.getValue();
        if (leftValue == null || rightValue == null) {
            comparisonArea.getChildren().add(Ui.muted("Select two models to compare."));
            return;
        }
        ModelDescriptor left = byLabel.get(leftValue);
        ModelDescriptor right = byLabel.get(rightValue);
        if (left == null || right == null) {
            comparisonArea.getChildren().add(Ui.muted(
                "The selected models are no longer available in the catalog."));
            return;
        }
        ArrayList<String> differences = new ArrayList<String>();
        addDifference(differences, "Provider", left.getProviderId(), right.getProviderId());
        addDifference(differences, "Context window",
            Long.toString(left.getContextWindow()), Long.toString(right.getContextWindow()));
        ModelCapabilities leftCaps = left.getCapabilities();
        ModelCapabilities rightCaps = right.getCapabilities();
        addDifference(differences, "Streaming", yesNo(leftCaps.isStreaming()),
            yesNo(rightCaps.isStreaming()));
        addDifference(differences, "Tools", yesNo(leftCaps.isTools()),
            yesNo(rightCaps.isTools()));
        addDifference(differences, "Structured output", yesNo(leftCaps.isStructuredOutput()),
            yesNo(rightCaps.isStructuredOutput()));
        addDifference(differences, "Reasoning", yesNo(leftCaps.isReasoning()),
            yesNo(rightCaps.isReasoning()));
        addDifference(differences, "Vision", yesNo(leftCaps.isVision()),
            yesNo(rightCaps.isVision()));
        addDifference(differences, "Prompt caching", yesNo(leftCaps.isPromptCaching()),
            yesNo(rightCaps.isPromptCaching()));
        if (differences.size() == 0) {
            comparisonArea.getChildren().add(
                Ui.muted("No reported differences between these models."));
            return;
        }
        for (int index = 0; index < differences.size(); index++) {
            Label row = new Label(differences.get(index));
            row.getStyleClass().add("list-title");
            row.setWrapText(true);
            comparisonArea.getChildren().add(row);
        }
    }

    private void addDifference(ArrayList<String> target, String name, String left, String right) {
        if (!left.equals(right)) {
            target.add(name + ": " + left + " vs " + right);
        }
    }

    private class FilterListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            refresh();
        }
    }

    private class DetailListener implements ChangeListener<ModelDescriptor> {
        public void changed(ObservableValue<? extends ModelDescriptor> source,
                            ModelDescriptor oldValue, ModelDescriptor newValue) {
            showDetail(newValue);
        }
    }

    private class ComparisonListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            updateComparison();
        }
    }

    private class ModelCellFactory
            implements Callback<ListView<ModelDescriptor>, ListCell<ModelDescriptor>> {
        public ListCell<ModelDescriptor> call(ListView<ModelDescriptor> view) {
            return new ModelCell();
        }
    }

    private class ModelCell extends ListCell<ModelDescriptor> {

        @Override
        protected void updateItem(ModelDescriptor item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            Label title = new Label(text(item.getDisplayName()));
            title.getStyleClass().add("list-title");
            Label subtitle = new Label(item.getProviderId() + " / " + item.getId());
            subtitle.getStyleClass().add("list-subtitle");
            setGraphic(new VBox(2, title, subtitle));
            setText(null);
        }
    }
}
