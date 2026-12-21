package com.tetherolide.ui.models;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableList;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableColumn;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Callback;

/**
 * Catalog behavior for the Models workspace: account/model options, in-memory
 * filtering and the catalog table rows.
 */
final class ModelCatalogController {

    private final ModelsView view;

    ModelCatalogController(ModelsView viewValue) {
        this.view = viewValue;
    }

    /** Restores the account choices, then rebuilds the model options and table. */
    void reloadOptions() {
        String firstAccount = view.leftAccountChoice.getValue();
        String secondAccount = view.rightAccountChoice.getValue();
        String manualAccount = view.manualAccountChoice.getValue();
        view.byLabel.clear();
        view.accountNames.clear();
        for (int index = 0; index < view.accounts.size(); index++) {
            view.accountNames.add(accountLabel(view.accounts.get(index)));
        }
        restoreAccount(view.leftAccountChoice, firstAccount);
        restoreAccount(view.rightAccountChoice, secondAccount);
        restoreAccount(view.manualAccountChoice, manualAccount);
        updateModelOptions(ModelsView.FIRST, view.leftChoice, view.leftOptions);
        updateModelOptions(ModelsView.SECOND, view.rightChoice, view.rightOptions);
        rebuildCatalog();
    }

    private void restoreAccount(ComboBox<String> box, String previous) {
        if (previous != null && view.accountNames.contains(previous)) {
            box.setValue(previous);
        } else if (view.accountNames.size() > 0) {
            box.setValue(view.accountNames.get(0));
        } else {
            box.setValue(null);
        }
    }

    private String accountLabel(ProviderAccount account) {
        return account.getDisplayName() + " (" + account.getProviderId() + ")";
    }

    private List<ModelDescriptor> modelsFor(ProviderAccount account) {
        ArrayList<ModelDescriptor> found = view.modelsByAccount.get(account.getId().toString());
        if (found == null) {
            return new ArrayList<ModelDescriptor>();
        }
        return found;
    }

    void updateModelOptions(int side, ComboBox<String> choice,
                            ObservableList<String> options) {
        String previous = choice.getValue();
        // Build off-list, then publish once so the ComboBox fires a single change.
        ArrayList<String> visible = new ArrayList<String>();
        ProviderAccount account = view.selectedAccount(side);
        if (account != null) {
            List<ModelDescriptor> found = modelsFor(account);
            for (int index = 0; index < found.size(); index++) {
                ModelDescriptor model = found.get(index);
                String label = label(model);
                view.byLabel.put(label, model);
                if (matchesFilter(model)) {
                    visible.add(label);
                }
            }
        }
        options.setAll(visible);
        if (previous != null && options.contains(previous)) {
            choice.setValue(previous);
        } else {
            choice.setValue(null);
        }
    }

    void rebuildCatalog() {
        ArrayList<ModelDescriptor> visible = new ArrayList<ModelDescriptor>();
        for (int index = 0; index < view.accounts.size(); index++) {
            List<ModelDescriptor> found = modelsFor(view.accounts.get(index));
            for (int modelIndex = 0; modelIndex < found.size(); modelIndex++) {
                ModelDescriptor model = found.get(modelIndex);
                view.byLabel.put(label(model), model);
                if (matchesFilter(model)) {
                    visible.add(model);
                }
            }
        }
        view.models.setAll(visible);
        view.listArea.getChildren().setAll(view.list);
        VBox.setVgrow(view.list, Priority.ALWAYS);
    }

    void applyFilterInMemory() {
        rebuildCatalog();
        updateModelOptions(ModelsView.FIRST, view.leftChoice, view.leftOptions);
        updateModelOptions(ModelsView.SECOND, view.rightChoice, view.rightOptions);
        view.details.showDetail(view.list.getSelectionModel().getSelectedItem());
    }

    private boolean matchesFilter(ModelDescriptor model) {
        return ModelsText.matchesFilter(view.filter.getText(), model.getId());
    }

    private String label(ModelDescriptor model) {
        return model.getProviderId() + " / " + model.getId();
    }

    TableColumn<ModelDescriptor, String> catalogColumn(String title, int field,
                                                       double width) {
        TableColumn<ModelDescriptor, String> column =
            new TableColumn<ModelDescriptor, String>(title);
        column.setCellValueFactory(new CatalogCellValue(field));
        column.setPrefWidth(width);
        return column;
    }

    /** Reads one column of a catalog model row. */
    private final class CatalogCellValue
            implements Callback<TableColumn.CellDataFeatures<ModelDescriptor, String>,
                ObservableValue<String>> {

        private final int field;

        CatalogCellValue(int fieldValue) {
            this.field = fieldValue;
        }

        public ObservableValue<String> call(
                TableColumn.CellDataFeatures<ModelDescriptor, String> features) {
            return new ReadOnlyStringWrapper(value(features.getValue()));
        }

        private String value(ModelDescriptor model) {
            if (model == null) {
                return "";
            }
            switch (field) {
                case 0:
                    ProviderAccount account = view.accountFor(model);
                    return account == null ? "unassigned" : account.getDisplayName();
                case 1:
                    String name = model.getDisplayName();
                    return name == null || name.length() == 0 ? view.text(model.getId()) : name;
                case 2:
                    return Long.toString(model.getContextWindow());
                case 3:
                    return ModelsView.capabilitySummary(model.getCapabilities());
                case 4:
                    return ModelsView.healthLabel(view.healthFor(model));
                default:
                    return "";
            }
        }
    }
}
