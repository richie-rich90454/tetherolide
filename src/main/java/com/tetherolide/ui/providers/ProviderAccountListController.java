package com.tetherolide.ui.providers;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.VBox;
import javafx.util.Callback;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Owns the account list presentation, selection reaction and deletion flow for
 * the Providers view.
 */
final class ProviderAccountListController {

    private final ProvidersView view;

    ProviderAccountListController(ProvidersView viewValue) {
        this.view = viewValue;
    }

    void install() {
        view.accountList.setCellFactory(
            new AccountCellFactory(view.accounts, view.accountModelCounts));
        view.accountList.getSelectionModel().selectedIndexProperty().addListener(
            new AccountSelectionListener());
    }

    void delete() {
        new DeleteHandler().handle(null);
    }

    private class AccountSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            if (view.applyingSnapshot) {
                return;
            }
            ProviderAccount account = view.selectedAccount();
            view.discoveredModels.clear();
            view.modelController.refresh();
            view.detailController.show(account);
            view.setDependentBusy(false);
            if (account != null) {
                view.tasks.loadModels(account.getId());
            } else {
                view.modelTable.setDisable(true);
            }
        }
    }

    private class DeleteHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            ProviderAccount account = view.selectedAccount();
            if (account == null) {
                Ui.setStatus(view.status, "Select an account first.");
                return;
            }
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            ThemeManager.install(confirm, view.state);
            confirm.setTitle("Delete provider account");
            confirm.setHeaderText("Delete account \"" + account.getDisplayName() + "\"?");
            confirm.setContentText("This removes the account, its stored credential reference "
                + "and its discovered models. This cannot be undone.");
            confirm.getButtonTypes().setAll(ButtonType.CANCEL, ButtonType.OK);
            confirm.initOwner(view.ownerWindow());
            Optional<ButtonType> answer = confirm.showAndWait();
            if (!answer.isPresent() || answer.get() != ButtonType.OK) {
                return;
            }
            UUID id = account.getId();
            view.deleteButton.setDisable(true);
            if (!view.tasks.delete(id)) {
                view.deleteButton.setDisable(false);
            }
        }
    }

    /** Rich account row: display name, provider and endpoint, state and model count. */
    private static class AccountCell extends ListCell<String> {

        private final List<ProviderAccount> accounts;
        private final List<Integer> counts;
        private final Label name = new Label();
        private final Label provider = new Label();
        private final Label stateLine = new Label();
        private final VBox layout = new VBox(2, name, provider, stateLine);

        AccountCell(List<ProviderAccount> accountValues, List<Integer> countValues) {
            this.accounts = accountValues;
            this.counts = countValues;
            name.getStyleClass().add("text-table");
            provider.getStyleClass().add("label-muted");
            stateLine.getStyleClass().add("text-metadata");
            provider.setWrapText(false);
            stateLine.setWrapText(true);
        }

        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            int index = getIndex();
            if (empty || item == null || index < 0 || index >= accounts.size()) {
                setText(null);
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            ProviderAccount account = accounts.get(index);
            int count = index < counts.size() ? counts.get(index).intValue() : -1;
            name.setText(account.getDisplayName());
            provider.setText(ProviderRows.providerLine(account));
            stateLine.setText(ProviderRows.stateLine(account, count));
            stateLine.getStyleClass().remove("status-error");
            if (ProviderRows.hasProblem(account)) {
                stateLine.getStyleClass().add("status-error");
            }
            setText(null);
            setGraphic(layout);
            // The row is drawn from a graphic, so the summary must be spoken explicitly.
            setAccessibleText(ProviderRows.accountAccessibleText(account, count));
        }
    }

    private static class AccountCellFactory implements Callback<ListView<String>,
            ListCell<String>> {

        private final List<ProviderAccount> accounts;
        private final List<Integer> counts;

        AccountCellFactory(List<ProviderAccount> accountValues, List<Integer> countValues) {
            this.accounts = accountValues;
            this.counts = countValues;
        }

        public ListCell<String> call(ListView<String> list) {
            return new AccountCell(accounts, counts);
        }
    }
}
