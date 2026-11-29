package com.tetherolide.ui.providers;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

/** Provider center: accounts, credentials by reference, and model discovery. */
public class ProvidersView {

    private final AppState state;
    private final ObservableList<String> accountNames = FXCollections.observableArrayList();
    private final ListView<String> accountList = new ListView<String>(accountNames);
    private final ArrayList<ProviderAccount> accounts = new ArrayList<ProviderAccount>();
    private final ObservableList<String> modelNames = FXCollections.observableArrayList();
    private final ListView<String> modelList = new ListView<String>(modelNames);
    private final ComboBox<String> providerBox = new ComboBox<String>();
    private final TextField nameField = new TextField();
    private final TextField endpointField = new TextField();
    private final PasswordField keyField = new PasswordField();
    private final Label status = new Label("Ready");
    private final java.util.concurrent.ExecutorService background =
        java.util.concurrent.Executors.newSingleThreadExecutor(
            new com.tetherolide.ui.components.UiThreadFactory("providers"));

    public ProvidersView(AppState stateValue) {
        this.state = stateValue;
        ArrayList<String> ids = new ArrayList<String>();
        List<ProviderDescriptor> profiles = state.getProviders().profiles();
        for (int index = 0; index < profiles.size(); index++) {
            ids.add(profiles.get(index).getId());
        }
        java.util.Collections.sort(ids);
        providerBox.setItems(FXCollections.observableArrayList(ids));
        if (ids.size() > 0) {
            providerBox.getSelectionModel().select(0);
        }
        refresh();
    }

    public Parent root() {
        BorderPane root = new BorderPane();
        GridPane form = new GridPane();
        form.setHgap(8);
        form.setVgap(8);
        form.setPadding(new Insets(12));
        form.add(new Label("Provider"), 0, 0);
        form.add(providerBox, 1, 0);
        form.add(new Label("Display name"), 0, 1);
        form.add(nameField, 1, 1);
        form.add(new Label("Endpoint"), 0, 2);
        form.add(endpointField, 1, 2);
        form.add(new Label("API key"), 0, 3);
        form.add(keyField, 1, 3);
        form.add(button("Add account", new AddHandler()), 1, 4);
        form.add(button("Discover models", new DiscoverHandler()), 1, 5);
        form.add(button("Delete account", new DeleteHandler()), 1, 6);

        VBox left = new VBox(8, new Label("Accounts"), accountList, form);
        VBox.setVgrow(accountList, Priority.ALWAYS);
        VBox right = new VBox(8, new Label("Discovered models"), modelList, status);
        VBox.setVgrow(modelList, Priority.ALWAYS);
        right.setPadding(new Insets(12));
        root.setLeft(left);
        root.setCenter(right);
        return root;
    }

    private Button button(String text, javafx.event.EventHandler<javafx.event.ActionEvent> handler) {
        Button button = new Button(text);
        button.setOnAction(handler);
        return button;
    }

    private void refresh() {
        accounts.clear();
        accounts.addAll(state.getProviders().listAccounts());
        accountNames.clear();
        for (int index = 0; index < accounts.size(); index++) {
            accountNames.add(accounts.get(index).getDisplayName());
        }
        int selected = accountList.getSelectionModel().getSelectedIndex();
        if (selected < 0 || selected >= accounts.size()) {
            selected = accounts.size() > 0 ? 0 : -1;
            accountList.getSelectionModel().select(selected);
        }
        showModels();
    }

    private void showModels() {
        modelNames.clear();
        int index = accountList.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= accounts.size()) {
            return;
        }
        List<ModelDescriptor> models = state.getProviders().models(accounts.get(index).getId());
        for (int position = 0; position < models.size(); position++) {
            modelNames.add(models.get(position).getId());
        }
    }

    private class AddHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            try {
                String provider = providerBox.getSelectionModel().getSelectedItem();
                ProviderAccount account = state.getProviders().addAccount(provider,
                    nameField.getText(), endpointField.getText(), keyField.getText());
                keyField.clear();
                status.setText("Added " + account.getDisplayName());
                refresh();
            } catch (Exception error) {
                status.setText("Error: " + error.getMessage());
            }
        }
    }

    private class DiscoverHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            final int index = accountList.getSelectionModel().getSelectedIndex();
            if (index < 0 || index >= accounts.size()) {
                status.setText("Select an account first");
                return;
            }
            final UUID id = accounts.get(index).getId();
            status.setText("Discovering models...");
            background.execute(new DiscoverTask(id));
        }
    }

    private void discover(final UUID id) {
        try {
            final int count = state.getProviders().discover(id);
            Platform.runLater(new DiscoveryResult(count, null));
        } catch (Exception error) {
            Platform.runLater(new DiscoveryResult(0, error.getMessage()));
        }
    }

    private class DiscoverTask implements Runnable {
        private final UUID id;
        DiscoverTask(UUID value) {
            this.id = value;
        }
        public void run() {
            discover(id);
        }
    }

    private class DiscoveryResult implements Runnable {
        private final int count;
        private final String error;
        DiscoveryResult(int countValue, String errorValue) {
            this.count = countValue;
            this.error = errorValue;
        }
        public void run() {
            if (error == null) {
                status.setText("Discovered " + count + " models");
                refresh();
            } else {
                status.setText("Discovery failed: " + error);
            }
        }
    }

    private class DeleteHandler implements javafx.event.EventHandler<javafx.event.ActionEvent> {
        public void handle(javafx.event.ActionEvent event) {
            int index = accountList.getSelectionModel().getSelectedIndex();
            if (index < 0 || index >= accounts.size()) {
                return;
            }
            try {
                state.getProviders().deleteAccount(accounts.get(index).getId());
                refresh();
                status.setText("Account deleted");
            } catch (Exception error) {
                status.setText("Error: " + error.getMessage());
            }
        }
    }
}
