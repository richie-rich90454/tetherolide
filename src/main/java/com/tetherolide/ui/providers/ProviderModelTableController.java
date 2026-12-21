package com.tetherolide.ui.providers;

import com.tetherolide.domain.ModelDescriptor;
import java.util.ArrayList;
import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.control.TableColumn;
import javafx.util.Callback;
import javafx.util.Duration;

/**
 * Owns the discovered-model table: its derived columns and the search-filtered
 * row list. The view keeps the controls and the listeners that trigger it.
 */
final class ProviderModelTableController {

    static final int SEARCH_DEBOUNCE_MILLIS = 150;

    private final ProvidersView view;
    // why: filtering on every keystroke rebuilds the table; wait for a typing pause.
    private final PauseTransition searchDebounce =
        new PauseTransition(Duration.millis(SEARCH_DEBOUNCE_MILLIS));

    ProviderModelTableController(ProvidersView viewValue) {
        this.view = viewValue;
        this.searchDebounce.setOnFinished(new DebouncedRefreshHandler());
    }

    void debouncedRefresh() {
        this.searchDebounce.playFromStart();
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
        // Build off-list, then publish once so the table fires a single change.
        ArrayList<ModelDescriptor> rows = new ArrayList<ModelDescriptor>();
        for (int index = 0; index < view.discoveredModels.size(); index++) {
            ModelDescriptor model = view.discoveredModels.get(index);
            if (ProviderRows.matches(model, query)) {
                rows.add(model);
            }
        }
        view.modelRows.setAll(rows);
        view.modelCountLabel.setText(rows.size() + " of " + view.discoveredModels.size());
        if (view.modelTable.getSortOrder().size() > 0) {
            view.modelTable.sort();
        }
    }

    private class DebouncedRefreshHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            refresh();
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
