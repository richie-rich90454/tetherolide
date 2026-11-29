package com.tetherolide.ui.models;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.List;

/** Model laboratory view: inspected descriptors and side-by-side comparison slots. */
public class ModelsView {

    private final AppState state;
    private final ObservableList<String> entries = FXCollections.observableArrayList();
    private final ListView<String> list = new ListView<String>(entries);
    private final TextField filter = new TextField();
    private final Label detail = new Label("Select a model");

    public ModelsView(AppState stateValue) {
        this.state = stateValue;
        filter.setPromptText("Filter model identifiers");
        filter.textProperty().addListener(new FilterListener());
        refresh();
    }

    public Parent root() {
        BorderPane root = new BorderPane();
        VBox left = new VBox(8, new Label("Discovered models"), filter, list);
        left.setPadding(new Insets(12));
        javafx.scene.control.SplitPane split = new javafx.scene.control.SplitPane(left, detail);
        split.setDividerPositions(0.45);
        root.setCenter(split);
        return root;
    }

    private void refresh() {
        entries.clear();
        List<ProviderAccount> accounts = state.getProviders().listAccounts();
        ArrayList<ModelDescriptor> all = new ArrayList<ModelDescriptor>();
        for (int index = 0; index < accounts.size(); index++) {
            all.addAll(state.getProviders().models(accounts.get(index).getId()));
        }
        String query = filter.getText() == null ? "" : filter.getText().toLowerCase();
        for (int index = 0; index < all.size(); index++) {
            ModelDescriptor model = all.get(index);
            if (query.length() == 0 || model.getId().toLowerCase().contains(query)) {
                entries.add(model.getProviderId() + " / " + model.getId());
            }
        }
    }

    private void showDetail(int index) {
        List<ProviderAccount> accounts = state.getProviders().listAccounts();
        for (int accountIndex = 0; accountIndex < accounts.size(); accountIndex++) {
            List<ModelDescriptor> models =
                state.getProviders().models(accounts.get(accountIndex).getId());
            int found = 0;
            for (int modelIndex = 0; modelIndex < models.size(); modelIndex++) {
                ModelDescriptor model = models.get(modelIndex);
                String label = model.getProviderId() + " / " + model.getId();
                if (label.equals(list.getSelectionModel().getSelectedItem())) {
                    found = modelIndex + 1;
                }
            }
            if (found > 0 && index == accountIndex) {
                ModelDescriptor model = models.get(found - 1);
                detail.setText("Model: " + model.getId() + "\nProvider: " + model.getProviderId()
                    + "\nContext window: " + model.getContextWindow()
                    + "\nStreaming: " + model.getCapabilities().isStreaming()
                    + "\nTools: " + model.getCapabilities().isTools()
                    + "\nPrompt caching: " + model.getCapabilities().isPromptCaching()
                    + "\nMetadata: " + model.getMetadataJson());
                detail.setWrapText(true);
                return;
            }
        }
    }

    private class FilterListener implements javafx.beans.value.ChangeListener<String> {
        public void changed(javafx.beans.value.ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            refresh();
        }
    }
}
