package com.tetherolide.ui.providers;

import com.tetherolide.domain.ModelDescriptor;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.TableColumn;
import javafx.util.Callback;

/**
 * Owns the discovered-model table: its derived columns and the search-filtered
 * row list. The view keeps the controls and the listeners that trigger it.
 */
final class ProviderModelTableController {

    private final ProvidersView view;

    ProviderModelTableController(ProvidersView viewValue) {
        this.view = viewValue;
    }

    void installColumns() {
        view.modelTable.getColumns().add(column("Model", 0, 240));
        view.modelTable.getColumns().add(column("Capabilities", 1, 170));
        view.modelTable.getColumns().add(column("Context", 2, 100));
        view.modelTable.getColumns().add(column("Availability", 3, 110));
    }

    private TableColumn<ModelDescriptor, String> column(String title, int field, double width) {
        TableColumn<ModelDescriptor, String> column =
            new TableColumn<ModelDescriptor, String>(title);
        column.setCellValueFactory(new ModelColumn(field));
        column.setPrefWidth(width);
        return column;
    }

    void refresh() {
        String query = view.modelSearch.getText() == null ? "" : view.modelSearch.getText();
        view.modelRows.clear();
        for (int index = 0; index < view.discoveredModels.size(); index++) {
            ModelDescriptor model = view.discoveredModels.get(index);
            if (ProviderRows.matches(model, query)) {
                view.modelRows.add(model);
            }
        }
        view.modelCountLabel.setText(view.modelRows.size() + " of "
            + view.discoveredModels.size());
        if (view.modelTable.getSortOrder().size() > 0) {
            view.modelTable.sort();
        }
    }

    /** Reads one derived text value for a model table column. */
    private static class ModelColumn implements Callback<TableColumn.CellDataFeatures<
            ModelDescriptor, String>, ObservableValue<String>> {

        private final int field;

        ModelColumn(int fieldValue) {
            this.field = fieldValue;
        }

        public ObservableValue<String> call(TableColumn.CellDataFeatures<ModelDescriptor,
                String> data) {
            ModelDescriptor model = data.getValue();
            String text;
            if (this.field == 0) {
                text = model.getId();
            } else if (this.field == 1) {
                text = ProviderRows.capabilityText(model);
            } else if (this.field == 2) {
                text = ProviderRows.contextText(model.getContextWindow());
            } else {
                text = ProviderRows.availabilityText(model);
            }
            return new ReadOnlyStringWrapper(text);
        }
    }
}
