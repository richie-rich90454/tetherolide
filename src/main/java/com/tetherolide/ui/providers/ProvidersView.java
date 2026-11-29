package com.tetherolide.ui.providers;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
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
    private final VBox accountContent = new VBox(8);
    private final VBox modelContent = new VBox(8);
    private final EmptyState accountEmpty = new EmptyState("providers", "No accounts yet",
        "Add a provider account below to connect an inference endpoint.");
    private final EmptyState modelEmpty = new EmptyState("models", "No discovered models",
        "Select an account, then choose Discover models.");
    private final Label status = new Label("Ready");
    private final ExecutorService background = Executors.newSingleThreadExecutor(
        new UiThreadFactory("providers"));

    public ProvidersView(AppState stateValue) {
        this.state = stateValue;
        providerBox.getStyleClass().add("combo-box");
        nameField.getStyleClass().add("text-field");
        endpointField.getStyleClass().add("text-field");
        keyField.getStyleClass().add("password-field");
        providerBox.setPromptText("Choose a provider");
        nameField.setPromptText("Display name");
        endpointField.setPromptText("Base URL (optional)");
        keyField.setPromptText("API key");
        status.getStyleClass().add("footer-hint");
        status.setWrapText(true);
        accountList.setPrefHeight(180);
        modelList.setPrefHeight(180);
        accountList.getSelectionModel().selectedIndexProperty().addListener(
            new AccountSelectionListener());
        ArrayList<String> ids = new ArrayList<String>();
        List<ProviderDescriptor> profiles = state.getProviders().profiles();
        for (int index = 0; index < profiles.size(); index++) {
            ids.add(profiles.get(index).getId());
        }
        Collections.sort(ids);
        providerBox.setItems(FXCollections.observableArrayList(ids));
        if (ids.size() > 0) {
            providerBox.getSelectionModel().select(0);
        }
        refresh();
    }

    public Parent root() {
        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page");
        scroll.setFitToWidth(true);

        VBox inner = new VBox(18);
        inner.getStyleClass().add("page-inner");
        inner.setMaxWidth(1100);
        inner.setPadding(new Insets(24));
        inner.getChildren().add(new PageHeader("Providers",
            "Accounts, endpoints and dynamically discovered models", null));
        inner.getChildren().add(new SectionCard("Add an account",
            "Credentials are stored encrypted and are never shown again after entry.",
            form()));
        inner.getChildren().add(new SectionCard("Configured accounts",
            "Select an account to inspect its discovered models.", accountContent));
        inner.getChildren().add(new SectionCard("Discovered models",
            "Models come from the provider catalog; nothing is hardcoded here.",
            modelContent));
        inner.getChildren().add(status);

        scroll.setContent(inner);
        return scroll;
    }

    private GridPane form() {
        GridPane form = new GridPane();
        form.setHgap(12);
        form.setVgap(8);
        ColumnConstraints labels = new ColumnConstraints();
        labels.setHgrow(Priority.NEVER);
        ColumnConstraints fields = new ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        form.getColumnConstraints().add(labels);
        form.getColumnConstraints().add(fields);
        form.add(new Label("Provider"), 0, 0);
        form.add(providerBox, 1, 0);
        form.add(new Label("Display name"), 0, 1);
        form.add(nameField, 1, 1);
        form.add(new Label("Endpoint"), 0, 2);
        form.add(endpointField, 1, 2);
        form.add(new Label("API key"), 0, 3);
        form.add(keyField, 1, 3);
        HBox actions = new HBox(8,
            Ui.button("Add account", "primary-button", new AddHandler()),
            Ui.button("Discover models", "ghost-button", new DiscoverHandler()),
            Ui.button("Delete account", "danger-button", new DeleteHandler()));
        form.add(actions, 1, 4);
        return form;
    }

    private void refresh() {
        accounts.clear();
        accounts.addAll(state.getProviders().listAccounts());
        accountNames.clear();
        for (int index = 0; index < accounts.size(); index++) {
            accountNames.add(accounts.get(index).getDisplayName());
        }
        accountContent.getChildren().setAll(accounts.isEmpty() ? accountEmpty : accountList);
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
            modelContent.getChildren().setAll(modelEmpty);
            return;
        }
        List<ModelDescriptor> models = state.getProviders().models(accounts.get(index).getId());
        for (int position = 0; position < models.size(); position++) {
            modelNames.add(models.get(position).getId());
        }
        modelContent.getChildren().setAll(models.isEmpty() ? modelEmpty : modelList);
    }

    private void selectAccount(UUID id) {
        for (int index = 0; index < accounts.size(); index++) {
            if (id.equals(accounts.get(index).getId())) {
                accountList.getSelectionModel().select(index);
                return;
            }
        }
    }

    private void discoverInBackground(UUID id) {
        try {
            int count = state.getProviders().discover(id);
            Platform.runLater(new DiscoveryPosted(count, null));
        } catch (Exception error) {
            Platform.runLater(new DiscoveryPosted(0, error.getMessage()));
        }
    }

    private class AddHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String provider = providerBox.getSelectionModel().getSelectedItem();
            if (provider == null || provider.length() == 0) {
                status.setText("Select a provider first.");
                return;
            }
            try {
                ProviderAccount account = state.getProviders().addAccount(provider,
                    nameField.getText(), endpointField.getText(), keyField.getText());
                keyField.clear();
                refresh();
                selectAccount(account.getId());
                status.setText("Added " + account.getDisplayName() + ".");
            } catch (Exception error) {
                status.setText("Could not add the account: " + error.getMessage());
            }
        }
    }

    private class DiscoverHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            int index = accountList.getSelectionModel().getSelectedIndex();
            if (index < 0 || index >= accounts.size()) {
                status.setText("Select an account first.");
                return;
            }
            UUID id = accounts.get(index).getId();
            status.setText("Discovering models in the background...");
            background.execute(new DiscoverTask(id));
        }
    }

    private class DeleteHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            int index = accountList.getSelectionModel().getSelectedIndex();
            if (index < 0 || index >= accounts.size()) {
                status.setText("Select an account first.");
                return;
            }
            try {
                state.getProviders().deleteAccount(accounts.get(index).getId());
                refresh();
                status.setText("Account deleted.");
            } catch (Exception error) {
                status.setText("Could not delete the account: " + error.getMessage());
            }
        }
    }

    // Discovery is the only network operation here, so it stays off the JavaFX thread.
    private class DiscoverTask implements Runnable {
        private final UUID id;

        DiscoverTask(UUID value) {
            this.id = value;
        }

        public void run() {
            discoverInBackground(id);
        }
    }

    private class DiscoveryPosted implements Runnable {
        private final int count;
        private final String error;

        DiscoveryPosted(int countValue, String errorValue) {
            this.count = countValue;
            this.error = errorValue;
        }

        public void run() {
            if (error == null) {
                refresh();
                status.setText("Discovered " + count + " model(s).");
            } else {
                status.setText("Discovery failed: " + error);
            }
        }
    }

    private class AccountSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            showModels();
        }
    }
}
