package com.tetherolide.ui.providers;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.auth.AuthorizationCodeFlow;
import com.tetherolide.provider.auth.DeviceAuthorization;
import com.tetherolide.provider.auth.DeviceAuthorizationFlow;
import com.tetherolide.provider.auth.OAuthConfig;
import com.tetherolide.provider.auth.OAuthSession;
import com.tetherolide.provider.auth.Pkce;
import com.tetherolide.provider.auth.TokenResponse;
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
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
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
    private final ComboBox<String> authTypeBox = new ComboBox<String>();
    private final TextField nameField = new TextField();
    private final TextField endpointField = new TextField();
    private final PasswordField keyField = new PasswordField();
    private final TextField authorizeUrlField = new TextField();
    private final TextField tokenUrlField = new TextField();
    private final TextField clientIdField = new TextField();
    private final TextField redirectUriField = new TextField();
    private final TextField scopesField = new TextField();
    private final TextField deviceUrlField = new TextField();
    private final VBox formHost = new VBox();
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
        authTypeBox.getStyleClass().add("combo-box");
        nameField.getStyleClass().add("text-field");
        endpointField.getStyleClass().add("text-field");
        keyField.getStyleClass().add("password-field");
        authorizeUrlField.getStyleClass().add("text-field");
        tokenUrlField.getStyleClass().add("text-field");
        clientIdField.getStyleClass().add("text-field");
        redirectUriField.getStyleClass().add("text-field");
        scopesField.getStyleClass().add("text-field");
        deviceUrlField.getStyleClass().add("text-field");
        providerBox.setPromptText("Choose a provider");
        authTypeBox.setItems(FXCollections.observableArrayList("api-key",
            "oauth-authorization-code-pkce", "device-code"));
        authTypeBox.getSelectionModel().select(0);
        authTypeBox.getSelectionModel().selectedItemProperty().addListener(
            new AuthTypeListener());
        nameField.setPromptText("Display name");
        endpointField.setPromptText("Base URL (optional)");
        keyField.setPromptText("API key");
        authorizeUrlField.setPromptText("Authorization URL from provider documentation");
        tokenUrlField.setPromptText("Token URL from provider documentation");
        clientIdField.setPromptText("Client ID");
        redirectUriField.setPromptText("Redirect URI");
        scopesField.setPromptText("Scopes, separated by spaces");
        deviceUrlField.setPromptText("Device authorization URL, if documented");
        formHost.getChildren().setAll(form());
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
            formHost));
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
        int row = 0;
        form.add(new Label("Provider"), 0, row);
        form.add(providerBox, 1, row);
        row++;
        form.add(new Label("Display name"), 0, row);
        form.add(nameField, 1, row);
        row++;
        form.add(new Label("Endpoint"), 0, row);
        form.add(endpointField, 1, row);
        row++;
        form.add(new Label("Authentication"), 0, row);
        form.add(authTypeBox, 1, row);
        row++;
        if (oauthSelected()) {
            form.add(new Label("Authorization URL"), 0, row);
            form.add(authorizeUrlField, 1, row);
            row++;
            form.add(new Label("Token URL"), 0, row);
            form.add(tokenUrlField, 1, row);
            row++;
            form.add(new Label("Client ID"), 0, row);
            form.add(clientIdField, 1, row);
            row++;
            form.add(new Label("Redirect URI"), 0, row);
            form.add(redirectUriField, 1, row);
            row++;
            form.add(new Label("Scopes"), 0, row);
            form.add(scopesField, 1, row);
            row++;
            form.add(new Label("Device URL (optional)"), 0, row);
            form.add(deviceUrlField, 1, row);
            row++;
        } else {
            form.add(new Label("API key"), 0, row);
            form.add(keyField, 1, row);
            row++;
        }
        HBox actions = new HBox(8,
            Ui.button("Add account", "primary-button", new AddHandler()),
            Ui.button("Start sign-in", "ghost-button", new SignInHandler()),
            Ui.button("Discover models", "ghost-button", new DiscoverHandler()),
            Ui.button("Delete account", "danger-button", new DeleteHandler()));
        form.add(actions, 1, row);
        return form;
    }

    private boolean oauthSelected() {
        String mode = authTypeBox.getSelectionModel().getSelectedItem();
        return mode != null && !"api-key".equals(mode);
    }

    private void updateForm() {
        formHost.getChildren().setAll(form());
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
                ProviderAccount account;
                if (oauthSelected()) {
                    String mode = authTypeBox.getSelectionModel().getSelectedItem();
                    OAuthConfig config = new OAuthConfig();
                    config.setAuthorizeUrl(authorizeUrlField.getText());
                    config.setTokenUrl(tokenUrlField.getText());
                    config.setClientId(clientIdField.getText());
                    config.setRedirectUri(redirectUriField.getText());
                    config.setScopes(scopesField.getText());
                    config.setDeviceAuthorizationUrl(deviceUrlField.getText());
                    config.setUsePkce("oauth-authorization-code-pkce".equals(mode));
                    account = state.getProviders().addOAuthAccount(provider,
                        nameField.getText(), endpointField.getText(), mode, config);
                    authorizeUrlField.clear();
                    tokenUrlField.clear();
                    clientIdField.clear();
                    redirectUriField.clear();
                    scopesField.clear();
                    deviceUrlField.clear();
                } else {
                    account = state.getProviders().addAccount(provider,
                        nameField.getText(), endpointField.getText(), keyField.getText());
                    keyField.clear();
                }
                refresh();
                selectAccount(account.getId());
                status.setText("Added " + account.getDisplayName() + ".");
            } catch (Exception error) {
                status.setText("Could not add the account: " + error.getMessage());
            }
        }
    }

    private class AuthTypeListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source, String oldValue,
                            String newValue) {
            updateForm();
        }
    }

    private class SignInHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            int index = accountList.getSelectionModel().getSelectedIndex();
            if (index < 0 || index >= accounts.size()) {
                status.setText("Select an account first.");
                return;
            }
            ProviderAccount account = accounts.get(index);
            String mode = account.getAuthType();
            if ("api-key".equals(mode) || "none".equals(mode)) {
                status.setText("This account does not use an OAuth sign-in flow.");
                return;
            }
            try {
                UUID id = account.getId();
                OAuthConfig config = state.getProviders().oauthConfig(id);
                OAuthSession session = state.getProviders().oauthSession(id);
                if ("device-code".equals(mode)) {
                    status.setText("Starting device sign-in...");
                    background.execute(new DeviceFlowTask(config, session));
                } else {
                    startCodeSignIn(config, session);
                }
            } catch (Exception error) {
                status.setText("Could not start sign-in: " + error.getMessage());
            }
        }
    }

    private void startCodeSignIn(OAuthConfig config, OAuthSession session) {
        try {
            String verifier = Pkce.createVerifier();
            String stateValue = UUID.randomUUID().toString();
            String url = new AuthorizationCodeFlow(config).authorizationUrl(stateValue, verifier);
            showReadOnly("Authorize in your browser", "Open this URL, sign in, then paste the "
                + "code from your redirect URL.\n\n" + url);
            TextInputDialog input = new TextInputDialog();
            input.setTitle("Authorization code");
            input.setHeaderText("Paste the authorization code from the redirect URL");
            String code = input.showAndWait().orElse("");
            if (code.trim().length() == 0) {
                status.setText("Sign-in canceled; no authorization code was entered.");
                return;
            }
            status.setText("Exchanging the authorization code in the background...");
            background.execute(new ExchangeTask(config, session, code.trim(), verifier));
        } catch (Exception error) {
            status.setText("Could not start sign-in: " + error.getMessage());
        }
    }

    private void showReadOnly(String title, String message) {
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        dialog.setTitle(title);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.OK);
        TextArea text = new TextArea(message);
        text.setEditable(false);
        text.setWrapText(true);
        text.setPrefRowCount(6);
        dialog.getDialogPane().setContent(text);
        dialog.showAndWait();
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

    // Discovery stays off the JavaFX thread.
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

    // Token network calls and credential writes stay off the JavaFX thread.
    private class ExchangeTask implements Runnable {
        private final OAuthConfig config;
        private final OAuthSession session;
        private final String code;
        private final String verifier;

        ExchangeTask(OAuthConfig configValue, OAuthSession sessionValue,
                     String codeValue, String verifierValue) {
            this.config = configValue;
            this.session = sessionValue;
            this.code = codeValue;
            this.verifier = verifierValue;
        }

        public void run() {
            try {
                // The verifier must match the one sent in the authorization request.
                TokenResponse response = new AuthorizationCodeFlow(config).exchange(code, verifier);
                session.save(response);
                Platform.runLater(new SignInPosted(null));
            } catch (Exception error) {
                Platform.runLater(new SignInPosted(error.getMessage()));
            }
        }
    }

    private class DeviceFlowTask implements Runnable {
        private final OAuthConfig config;
        private final OAuthSession session;

        DeviceFlowTask(OAuthConfig configValue, OAuthSession sessionValue) {
            this.config = configValue;
            this.session = sessionValue;
        }

        public void run() {
            try {
                DeviceAuthorizationFlow flow = new DeviceAuthorizationFlow(config);
                DeviceAuthorization authorization = flow.request();
                Platform.runLater(new DeviceCodePosted(authorization.getVerificationUri(),
                    authorization.getUserCode()));
                TokenResponse response = flow.poll(authorization);
                session.save(response);
                Platform.runLater(new SignInPosted(null));
            } catch (Exception error) {
                Platform.runLater(new SignInPosted(error.getMessage()));
            }
        }
    }

    private class DeviceCodePosted implements Runnable {
        private final String uri;
        private final String userCode;

        DeviceCodePosted(String uriValue, String codeValue) {
            this.uri = uriValue;
            this.userCode = codeValue;
        }

        public void run() {
            showReadOnly("Device sign-in", "Visit " + uri + "\nand enter code " + userCode);
        }
    }

    private class SignInPosted implements Runnable {
        private final String error;

        SignInPosted(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            if (error == null) {
                status.setText("Sign-in complete. Tokens are stored by reference.");
            } else {
                status.setText("Sign-in failed: " + error);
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
