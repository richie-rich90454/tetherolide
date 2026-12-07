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
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Parent;
import javafx.scene.Node;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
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
import javafx.stage.Window;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Provider center: accounts, credentials by reference, and model discovery. */
public class ProvidersView {

    private static final double COMPACT_WIDTH = 900;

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
    private final Label status = new Label("");
    private final Label loading = new Label("Loading provider accounts...");
    private final Button addButton = Ui.button("Add account", "primary-button", new AddHandler());
    private final Button signInButton = Ui.button("Start sign-in", "subtle-button",
        new SignInHandler());
    private final Button discoverButton = Ui.button("Discover models", "subtle-button",
        new DiscoverHandler());
    private final Button deleteButton = Ui.button("Delete account", "danger-button",
        new DeleteHandler());
    private final Button ollamaButton = Ui.button("Ollama", "subtle-button",
        new LocalRuntimeHandler("ollama", "Ollama (local)", "http://localhost:11434"));
    private final Button lmStudioButton = Ui.button("LM Studio", "subtle-button",
        new LocalRuntimeHandler("lmstudio", "LM Studio (local)", "http://localhost:1234"));
    private final Button localAiButton = Ui.button("LocalAI / llama.cpp", "subtle-button",
        new LocalRuntimeHandler("localai", "LocalAI (local)", "http://localhost:8080"));
    private final Button vllmButton = Ui.button("vLLM", "subtle-button",
        new LocalRuntimeHandler("vllm", "vLLM (local)", "http://localhost:8000"));
    // A bounded queue keeps rapid clicks from stacking credential and database work.
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("providers"), new ThreadPoolExecutor.AbortPolicy());
    private boolean applyingSnapshot;
    private boolean compactForm;
    private StackRow accountsWorkspace;

    public ProvidersView(AppState stateValue) {
        this.state = stateValue;
        configureFormFields();
        configureLists();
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
        submit(new RefreshTask(null));
    }

    private void configureFormFields() {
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
        providerBox.setAccessibleText("Provider");
        authTypeBox.setAccessibleText("Authentication type");
        authTypeBox.setItems(FXCollections.observableArrayList("api-key",
            "oauth-authorization-code-pkce", "device-code"));
        authTypeBox.getSelectionModel().select(0);
        authTypeBox.getSelectionModel().selectedItemProperty().addListener(
            new AuthTypeListener());
        nameField.setPromptText("Display name");
        nameField.setAccessibleText("Account display name");
        endpointField.setPromptText("Base URL (optional)");
        endpointField.setAccessibleText("Endpoint base URL");
        keyField.setPromptText("API key");
        keyField.setAccessibleText("API key");
        authorizeUrlField.setPromptText("Authorization URL from provider documentation");
        authorizeUrlField.setAccessibleText("Authorization URL");
        tokenUrlField.setPromptText("Token URL from provider documentation");
        tokenUrlField.setAccessibleText("Token URL");
        clientIdField.setPromptText("Client ID");
        clientIdField.setAccessibleText("OAuth client ID");
        redirectUriField.setPromptText("Redirect URI");
        redirectUriField.setAccessibleText("OAuth redirect URI");
        scopesField.setPromptText("Scopes, separated by spaces");
        scopesField.setAccessibleText("OAuth scopes");
        deviceUrlField.setPromptText("Device authorization URL, if documented");
        deviceUrlField.setAccessibleText("Device authorization URL");
    }

    private void configureLists() {
        formHost.getChildren().setAll(form());
        status.getStyleClass().add("footer-hint");
        status.setAccessibleRole(AccessibleRole.TEXT);
        status.setWrapText(true);
        loading.getStyleClass().add("footer-hint");
        accountContent.getChildren().setAll(loading);
        setDependentBusy(true);
        FocusSupport.install(addButton, "Add provider account");
        FocusSupport.install(signInButton, "Start provider sign-in");
        FocusSupport.install(discoverButton, "Discover models for the selected account");
        FocusSupport.install(deleteButton, "Delete the selected account");
        FocusSupport.install(ollamaButton, "Connect the local Ollama server");
        FocusSupport.install(lmStudioButton, "Connect the local LM Studio server");
        FocusSupport.install(localAiButton, "Connect the local LocalAI or llama.cpp server");
        FocusSupport.install(vllmButton, "Connect the local vLLM server");
        accountList.setPrefHeight(180);
        modelList.setPrefHeight(180);
        accountList.setAccessibleText("Configured provider accounts");
        modelList.setAccessibleText("Models discovered for the selected account");
        accountList.getSelectionModel().selectedIndexProperty().addListener(
            new AccountSelectionListener());
    }

    public Parent root() {
        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page");
        scroll.setFitToWidth(true);

        VBox inner = new VBox();
        inner.getStyleClass().add("page-inner");
        inner.getChildren().add(new PageHeader("Providers",
            "Connect model services, manage credentials, and inspect available models.", null));
        inner.getChildren().add(new SectionCard("Local runtimes",
            "Connect to an inference server already running on this machine.",
            new HBox(8, ollamaButton, lmStudioButton, localAiButton, vllmButton)));
        VBox accountColumn = new VBox(14);
        accountColumn.getStyleClass().add("workspace-column");
        accountColumn.getChildren().add(new SectionCard("Connect an account",
            "Credentials are stored encrypted and are never shown again after entry.", formHost));
        VBox inventoryColumn = new VBox(14);
        inventoryColumn.getStyleClass().add("workspace-column");
        inventoryColumn.getChildren().add(new SectionCard("Configured accounts",
            "Select an account to inspect its discovered models.", accountContent));
        inventoryColumn.getChildren().add(new SectionCard("Discovered models",
            "Models are loaded from the selected provider account.", modelContent));
        HBox.setHgrow(accountColumn, Priority.ALWAYS);
        HBox.setHgrow(inventoryColumn, Priority.ALWAYS);
        accountsWorkspace = new StackRow(16, accountColumn, inventoryColumn);
        inner.getChildren().add(accountsWorkspace.node());
        inner.getChildren().add(status);

        scroll.setContent(inner);
        scroll.widthProperty().addListener(new WidthListener());
        accountsWorkspace.apply(scroll.getWidth());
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
        row = addFormRow(form, "Provider", providerBox, row);
        row = addFormRow(form, "Display name", nameField, row);
        row = addFormRow(form, "Endpoint", endpointField, row);
        row = addFormRow(form, "Authentication", authTypeBox, row);
        if (oauthSelected()) {
            row = addFormRow(form, "Authorization URL", authorizeUrlField, row);
            row = addFormRow(form, "Token URL", tokenUrlField, row);
            row = addFormRow(form, "Client ID", clientIdField, row);
            row = addFormRow(form, "Redirect URI", redirectUriField, row);
            row = addFormRow(form, "Scopes", scopesField, row);
            row = addFormRow(form, "Device URL (optional)", deviceUrlField, row);
        } else {
            row = addFormRow(form, "API key", keyField, row);
        }
        if (compactForm) {
            form.add(new VBox(8, addButton, signInButton, discoverButton, deleteButton), 0, row);
        } else {
            form.add(new HBox(8, addButton, signInButton, discoverButton, deleteButton), 1, row);
        }
        return form;
    }

    private int addFormRow(GridPane form, String text, Node control, int row) {
        form.add(fieldLabel(text, control), 0, row);
        if (compactForm) {
            form.add(control, 0, row + 1);
            return row + 2;
        }
        form.add(control, 1, row);
        return row + 1;
    }

    private Label fieldLabel(String text, Node control) {
        Label label = new Label(text);
        label.setLabelFor(control);
        return label;
    }

    private boolean oauthSelected() {
        String mode = authTypeBox.getSelectionModel().getSelectedItem();
        return mode != null && !"api-key".equals(mode);
    }

    /**
     * True when the page is narrow enough that fixed rows must stack vertically.
     * Package-private so it can be tested without starting JavaFX.
     */
    static boolean stacked(double width) {
        return width > 0 && width < COMPACT_WIDTH;
    }

    private void setDependentBusy(boolean busy) {
        signInButton.setDisable(busy);
        discoverButton.setDisable(busy);
        deleteButton.setDisable(busy);
    }

    private void updateForm() {
        formHost.getChildren().setAll(form());
    }

    private boolean submit(Runnable task) {
        try {
            background.execute(task);
            return true;
        } catch (RejectedExecutionException error) {
            Ui.setStatus(status, "Too many pending tasks; try again shortly.");
            return false;
        }
    }

    // Database reads stay off the JavaFX application thread.
    private AccountSnapshot loadSnapshot(UUID focusValue) {
        ArrayList<ProviderAccount> found = new ArrayList<ProviderAccount>(
            state.getProviders().listAccounts());
        UUID focus = focusValue;
        if (focus == null && found.size() > 0) {
            focus = found.get(0).getId();
        }
        ArrayList<ModelDescriptor> models = new ArrayList<ModelDescriptor>();
        if (focus != null) {
            models.addAll(state.getProviders().models(focus));
        }
        return new AccountSnapshot(found, models, focus);
    }

    private UUID selectedAccountId() {
        int index = accountList.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= accounts.size()) {
            return null;
        }
        return accounts.get(index).getId();
    }

    private void applySnapshot(AccountSnapshot snapshot) {
        accounts.clear();
        accounts.addAll(snapshot.getAccounts());
        accountNames.clear();
        for (int index = 0; index < accounts.size(); index++) {
            accountNames.add(accounts.get(index).getDisplayName());
        }
        accountContent.getChildren().setAll(accounts.isEmpty() ? accountEmpty : accountList);
        UUID focus = snapshot.getFocusId();
        int selected = -1;
        if (focus != null) {
            for (int index = 0; index < accounts.size(); index++) {
                if (focus.equals(accounts.get(index).getId())) {
                    selected = index;
                }
            }
        }
        applyingSnapshot = true;
        accountList.getSelectionModel().select(selected);
        applyingSnapshot = false;
        if (selected < 0) {
            modelNames.clear();
            modelContent.getChildren().setAll(modelEmpty);
        } else {
            applyModels(focus, snapshot.getModels());
        }
        setDependentBusy(false);
    }

    private void applyModels(UUID accountId, ArrayList<ModelDescriptor> models) {
        if (accountId == null || !accountId.equals(selectedAccountId())) {
            return;
        }
        modelNames.clear();
        for (int index = 0; index < models.size(); index++) {
            modelNames.add(models.get(index).getId());
        }
        modelContent.getChildren().setAll(models.isEmpty() ? modelEmpty : modelList);
    }

    private void discoverInBackground(UUID id) {
        try {
            int count = state.getProviders().discover(id);
            Platform.runLater(new DiscoveryPosted(count, null, id));
        } catch (Exception error) {
            Platform.runLater(new DiscoveryPosted(0, error.getMessage(), id));
        }
    }

    private class AddHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String provider = providerBox.getSelectionModel().getSelectedItem();
            if (provider == null || provider.length() == 0) {
                Ui.setStatus(status, "Select a provider first.");
                return;
            }
            String mode = authTypeBox.getSelectionModel().getSelectedItem();
            boolean oauth = oauthSelected();
            OAuthConfig config = null;
            if (oauth) {
                config = new OAuthConfig();
                config.setAuthorizeUrl(authorizeUrlField.getText());
                config.setTokenUrl(tokenUrlField.getText());
                config.setClientId(clientIdField.getText());
                config.setRedirectUri(redirectUriField.getText());
                config.setScopes(scopesField.getText());
                config.setDeviceAuthorizationUrl(deviceUrlField.getText());
                config.setUsePkce("oauth-authorization-code-pkce".equals(mode));
            }
            addButton.setDisable(true);
            AddTask task = new AddTask(provider, nameField.getText(), endpointField.getText(),
                keyField.getText(), mode, config, oauth);
            if (!submit(task)) {
                addButton.setDisable(false);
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
                Ui.setStatus(status, "Select an account first.");
                return;
            }
            ProviderAccount account = accounts.get(index);
            String mode = account.getAuthType();
            if ("api-key".equals(mode) || "none".equals(mode)) {
                Ui.setStatus(status, "This account does not use an OAuth sign-in flow.");
                return;
            }
            signInButton.setDisable(true);
            Ui.setStatus(status, "Loading sign-in details in the background...");
            if (!submit(new LoadSignInTask(account.getId(), mode))) {
                signInButton.setDisable(false);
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
            ThemeManager.install(input, state);
            input.setTitle("Authorization code");
            input.setHeaderText("Paste the authorization code or the full redirect URL. "
                + "When the provider returns a state value it must match this request.");
            String pasted = input.showAndWait().orElse("");
            String code = authorizationCode(pasted);
            String returnedState = authorizationState(pasted);
            if (!stateMatches(stateValue, returnedState)) {
                signInButton.setDisable(false);
                Ui.setStatusError(status, "Sign-in rejected: the returned state does not "
                    + "match this authorization request.");
                return;
            }
            if (code.trim().length() == 0) {
                signInButton.setDisable(false);
                Ui.setStatus(status, "Sign-in canceled; no authorization code was entered.");
                return;
            }
            Ui.setStatus(status, "Exchanging the authorization code in the background...");
            if (!submit(new ExchangeTask(config, session, code.trim(), verifier))) {
                signInButton.setDisable(false);
            }
        } catch (Exception error) {
            signInButton.setDisable(false);
            Ui.setStatusError(status, "Could not start sign-in: " + error.getMessage());
        }
    }

    /** The pasted redirect URL may carry the code; a bare code is accepted too. */
    static String authorizationCode(String pasted) {
        String code = parameterValue(pasted, "code");
        if (code.length() > 0) {
            return code;
        }
        return pasted == null ? "" : pasted.trim();
    }

    static String authorizationState(String pasted) {
        return parameterValue(pasted, "state");
    }

    /** An empty returned state means the provider did not echo one; nothing to compare. */
    static boolean stateMatches(String expected, String returned) {
        return returned == null || returned.length() == 0 || returned.equals(expected);
    }

    private static String parameterValue(String text, String name) {
        if (text == null || name == null || name.length() == 0) {
            return "";
        }
        int index = 0;
        while (index < text.length()) {
            int found = text.indexOf(name, index);
            if (found < 0) {
                return "";
            }
            int equals = found + name.length();
            boolean boundary = found == 0
                || text.charAt(found - 1) == '?' || text.charAt(found - 1) == '&'
                || text.charAt(found - 1) == '#';
            if (boundary && equals < text.length() && text.charAt(equals) == '=') {
                int end = equals + 1;
                while (end < text.length() && text.charAt(end) != '&' && text.charAt(end) != '#') {
                    end++;
                }
                return decodeQuery(text.substring(equals + 1, end));
            }
            index = equals;
        }
        return "";
    }

    private static String decodeQuery(String value) {
        try {
            return java.net.URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException malformed) {
            return value;
        }
    }

    private void showReadOnly(String title, String message) {
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        ThemeManager.install(dialog, state);
        dialog.setTitle(title);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.OK);
        TextArea text = new TextArea(message);
        text.setEditable(false);
        text.setWrapText(true);
        text.setPrefRowCount(6);
        dialog.getDialogPane().setContent(text);
        dialog.showAndWait();
    }

    private void setLocalBusy(boolean busy) {
        ollamaButton.setDisable(busy);
        lmStudioButton.setDisable(busy);
        localAiButton.setDisable(busy);
        vllmButton.setDisable(busy);
    }

    /** Adds (or reuses) a local account and runs discovery in one bounded task. */
    private class LocalRuntimeHandler implements EventHandler<ActionEvent> {

        private final String provider;
        private final String name;
        private final String endpoint;

        LocalRuntimeHandler(String providerValue, String nameValue, String endpointValue) {
            this.provider = providerValue;
            this.name = nameValue;
            this.endpoint = endpointValue;
        }

        public void handle(ActionEvent event) {
            setLocalBusy(true);
            Ui.setStatus(status, "Connecting to " + this.endpoint + "...");
            LocalRuntimeTask task = new LocalRuntimeTask(this.provider, this.name, this.endpoint);
            if (!submit(task)) {
                setLocalBusy(false);
            }
        }
    }

    private class LocalRuntimeTask implements Runnable {

        private final String provider;
        private final String name;
        private final String endpoint;

        LocalRuntimeTask(String providerValue, String nameValue, String endpointValue) {
            this.provider = providerValue;
            this.name = nameValue;
            this.endpoint = endpointValue;
        }

        public void run() {
            UUID id = null;
            int count = 0;
            String error = null;
            try {
                ArrayList<ProviderAccount> existing = new ArrayList<ProviderAccount>(
                    state.getProviders().listAccounts());
                for (int index = 0; index < existing.size(); index++) {
                    ProviderAccount candidate = existing.get(index);
                    if (this.provider.equals(candidate.getProviderId())
                            && this.endpoint.equals(candidate.getEndpoint())) {
                        id = candidate.getId();
                        break;
                    }
                }
                if (id == null) {
                    id = state.getProviders().addAccount(this.provider, this.name,
                        this.endpoint, "").getId();
                }
                count = state.getProviders().discover(id);
            } catch (Exception failure) {
                error = failure.getMessage();
            }
            Platform.runLater(new LocalRuntimePosted(this.name, count, id, error));
        }
    }

    private class LocalRuntimePosted implements Runnable {

        private final String name;
        private final int count;
        private final UUID id;
        private final String error;

        LocalRuntimePosted(String nameValue, int countValue, UUID idValue, String errorValue) {
            this.name = nameValue;
            this.count = countValue;
            this.id = idValue;
            this.error = errorValue;
        }

        public void run() {
            setLocalBusy(false);
            if (this.error != null) {
                Ui.setStatusError(status, "Could not connect " + this.name + ": " + this.error);
                return;
            }
            ArrayList<ProviderAccount> found = new ArrayList<ProviderAccount>(
                state.getProviders().listAccounts());
            ArrayList<ModelDescriptor> models = new ArrayList<ModelDescriptor>();
            if (this.id != null) {
                models.addAll(state.getProviders().models(this.id));
            }
            applySnapshot(new AccountSnapshot(found, models, this.id));
            Ui.setStatusSuccess(status, this.name + " connected; " + this.count
                + " model(s) discovered. Select a model to start chatting.");
        }
    }

    private class DiscoverHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            int index = accountList.getSelectionModel().getSelectedIndex();
            if (index < 0 || index >= accounts.size()) {
                Ui.setStatus(status, "Select an account first.");
                return;
            }
            UUID id = accounts.get(index).getId();
            Ui.setStatus(status, "Discovering models in the background...");
            discoverButton.setDisable(true);
            if (!submit(new DiscoverTask(id))) {
                discoverButton.setDisable(false);
            }
        }
    }

    private class DeleteHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            int index = accountList.getSelectionModel().getSelectedIndex();
            if (index < 0 || index >= accounts.size()) {
                Ui.setStatus(status, "Select an account first.");
                return;
            }
            ProviderAccount account = accounts.get(index);
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            ThemeManager.install(confirm, state);
            confirm.setTitle("Delete provider account");
            confirm.setHeaderText("Delete account \"" + account.getDisplayName() + "\"?");
            confirm.setContentText("This removes the account, its stored credential reference "
                + "and its discovered models. This cannot be undone.");
            confirm.getButtonTypes().setAll(ButtonType.CANCEL, ButtonType.OK);
            confirm.initOwner(window());
            Optional<ButtonType> answer = confirm.showAndWait();
            if (!answer.isPresent() || answer.get() != ButtonType.OK) {
                return;
            }
            UUID id = account.getId();
            deleteButton.setDisable(true);
            if (!submit(new DeleteTask(id))) {
                deleteButton.setDisable(false);
            }
        }
    }

    private Window window() {
        return accountList.getScene() == null ? null : accountList.getScene().getWindow();
    }

    // Discovery stays off the JavaFX thread.
    private class DiscoverTask implements Runnable {
        private final UUID id;

        DiscoverTask(UUID value) {
            this.id = value;
        }

        public void run() {
            discoverInBackground(this.id);
        }
    }

    private class RefreshTask implements Runnable {
        private final UUID focus;

        RefreshTask(UUID focusValue) {
            this.focus = focusValue;
        }

        public void run() {
            try {
                Platform.runLater(new RefreshPosted(loadSnapshot(this.focus), null));
            } catch (Exception error) {
                Platform.runLater(new RefreshPosted(null, error.getMessage()));
            }
        }
    }

    private class RefreshPosted implements Runnable {
        private final AccountSnapshot snapshot;
        private final String error;

        RefreshPosted(AccountSnapshot snapshotValue, String errorValue) {
            this.snapshot = snapshotValue;
            this.error = errorValue;
        }

        public void run() {
            if (this.error != null) {
                setDependentBusy(false);
                accountContent.getChildren().setAll(accountEmpty);
                Ui.setStatusError(status, "Could not refresh accounts: " + this.error);
                return;
            }
            applySnapshot(this.snapshot);
        }
    }

    private class AddTask implements Runnable {
        private final String provider;
        private final String name;
        private final String endpoint;
        private final String key;
        private final String mode;
        private final OAuthConfig config;
        private final boolean oauth;

        AddTask(String providerValue, String nameValue, String endpointValue, String keyValue,
                String modeValue, OAuthConfig configValue, boolean oauthValue) {
            this.provider = providerValue;
            this.name = nameValue;
            this.endpoint = endpointValue;
            this.key = keyValue;
            this.mode = modeValue;
            this.config = configValue;
            this.oauth = oauthValue;
        }

        public void run() {
            try {
                ProviderAccount account;
                if (this.oauth) {
                    account = state.getProviders().addOAuthAccount(this.provider, this.name,
                        this.endpoint, this.mode, this.config);
                } else {
                    account = state.getProviders().addAccount(this.provider, this.name,
                        this.endpoint, this.key);
                }
                Platform.runLater(new AddPosted(account, loadSnapshot(account.getId()),
                    this.oauth, null));
            } catch (Exception error) {
                Platform.runLater(new AddPosted(null, null, this.oauth, error.getMessage()));
            }
        }
    }

    private class AddPosted implements Runnable {
        private final ProviderAccount account;
        private final AccountSnapshot snapshot;
        private final boolean oauth;
        private final String error;

        AddPosted(ProviderAccount accountValue, AccountSnapshot snapshotValue,
                  boolean oauthValue, String errorValue) {
            this.account = accountValue;
            this.snapshot = snapshotValue;
            this.oauth = oauthValue;
            this.error = errorValue;
        }

        public void run() {
            addButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(status, "Could not add the account: " + this.error);
                return;
            }
            applySnapshot(this.snapshot);
            if (this.oauth) {
                authorizeUrlField.clear();
                tokenUrlField.clear();
                clientIdField.clear();
                redirectUriField.clear();
                scopesField.clear();
                deviceUrlField.clear();
            } else {
                keyField.clear();
            }
            Ui.setStatusSuccess(status, "Added " + this.account.getDisplayName() + ".");
        }
    }

    private class DeleteTask implements Runnable {
        private final UUID id;

        DeleteTask(UUID value) {
            this.id = value;
        }

        public void run() {
            try {
                state.getProviders().deleteAccount(this.id);
                Platform.runLater(new DeletePosted(loadSnapshot(null), null));
            } catch (Exception error) {
                Platform.runLater(new DeletePosted(null, error.getMessage()));
            }
        }
    }

    private class DeletePosted implements Runnable {
        private final AccountSnapshot snapshot;
        private final String error;

        DeletePosted(AccountSnapshot snapshotValue, String errorValue) {
            this.snapshot = snapshotValue;
            this.error = errorValue;
        }

        public void run() {
            deleteButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(status, "Could not delete the account: " + this.error);
                return;
            }
            applySnapshot(this.snapshot);
            Ui.setStatusSuccess(status, "Account deleted.");
        }
    }

    private class LoadModelsTask implements Runnable {
        private final UUID id;

        LoadModelsTask(UUID value) {
            this.id = value;
        }

        public void run() {
            try {
                ArrayList<ModelDescriptor> models = new ArrayList<ModelDescriptor>(
                    state.getProviders().models(this.id));
                Platform.runLater(new ModelsPosted(this.id, models));
            } catch (Exception error) {
                Platform.runLater(new ModelsPosted(this.id,
                    new ArrayList<ModelDescriptor>()));
            }
        }
    }

    private class ModelsPosted implements Runnable {
        private final UUID id;
        private final ArrayList<ModelDescriptor> models;

        ModelsPosted(UUID value, ArrayList<ModelDescriptor> values) {
            this.id = value;
            this.models = values;
        }

        public void run() {
            applyModels(this.id, this.models);
        }
    }

    private class DiscoveryPosted implements Runnable {
        private final int count;
        private final String error;
        private final UUID id;

        DiscoveryPosted(int countValue, String errorValue, UUID idValue) {
            this.count = countValue;
            this.error = errorValue;
            this.id = idValue;
        }

        public void run() {
            discoverButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(status, "Discovery failed: " + this.error);
                return;
            }
            Ui.setStatusSuccess(status, "Discovered " + this.count + " model(s).");
            submit(new RefreshTask(this.id));
        }
    }

    // Token configuration reads and network calls stay off the JavaFX thread.
    private class LoadSignInTask implements Runnable {
        private final UUID id;
        private final String mode;

        LoadSignInTask(UUID idValue, String modeValue) {
            this.id = idValue;
            this.mode = modeValue;
        }

        public void run() {
            try {
                OAuthConfig config = state.getProviders().oauthConfig(this.id);
                OAuthSession session = state.getProviders().oauthSession(this.id);
                Platform.runLater(new SignInReady(this.mode, config, session));
            } catch (Exception error) {
                Platform.runLater(new SignInFailed(error.getMessage()));
            }
        }
    }

    private class SignInReady implements Runnable {
        private final String mode;
        private final OAuthConfig config;
        private final OAuthSession session;

        SignInReady(String modeValue, OAuthConfig configValue, OAuthSession sessionValue) {
            this.mode = modeValue;
            this.config = configValue;
            this.session = sessionValue;
        }

        public void run() {
            if ("device-code".equals(this.mode)) {
                Ui.setStatus(status, "Starting device sign-in...");
                if (!submit(new DeviceFlowTask(this.config, this.session))) {
                    signInButton.setDisable(false);
                }
            } else {
                startCodeSignIn(this.config, this.session);
            }
        }
    }

    private class SignInFailed implements Runnable {
        private final String error;

        SignInFailed(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            signInButton.setDisable(false);
            Ui.setStatusError(status, "Could not start sign-in: " + this.error);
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
            signInButton.setDisable(false);
            if (error == null) {
                Ui.setStatusSuccess(status, "Sign-in complete. Tokens are stored by reference.");
            } else {
                Ui.setStatusError(status, "Sign-in failed: " + error);
            }
        }
    }

    private class AccountSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            if (applyingSnapshot) {
                return;
            }
            UUID id = selectedAccountId();
            if (id != null) {
                submit(new LoadModelsTask(id));
            }
        }
    }

    private class WidthListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            double width = newValue.doubleValue();
            boolean narrow = stacked(width);
            if (narrow != compactForm) {
                compactForm = narrow;
                updateForm();
            }
            if (accountsWorkspace != null) {
                accountsWorkspace.apply(width);
            }
        }
    }

    /** Swaps a horizontal row for a vertical stack below the compact threshold. */
    private static final class StackRow {

        private final HBox row;
        private final VBox column = new VBox();
        private final VBox host = new VBox();
        private boolean narrow;

        StackRow(double spacing, Node... children) {
            this.row = new HBox(spacing, children);
            this.column.setSpacing(spacing);
            this.host.getChildren().add(this.row);
        }

        VBox node() {
            return this.host;
        }

        void apply(double width) {
            boolean stack = stacked(width);
            if (stack == this.narrow) {
                return;
            }
            this.narrow = stack;
            if (stack) {
                ArrayList<Node> items = new ArrayList<Node>(this.row.getChildren());
                this.row.getChildren().clear();
                this.column.getChildren().setAll(items);
                this.host.getChildren().setAll(this.column);
            } else {
                ArrayList<Node> items = new ArrayList<Node>(this.column.getChildren());
                this.column.getChildren().clear();
                this.row.getChildren().setAll(items);
                this.host.getChildren().setAll(this.row);
            }
        }
    }

    private static class AccountSnapshot {
        private final ArrayList<ProviderAccount> accounts;
        private final ArrayList<ModelDescriptor> models;
        private final UUID focusId;

        AccountSnapshot(ArrayList<ProviderAccount> accountValues,
                        ArrayList<ModelDescriptor> modelValues, UUID focusValue) {
            this.accounts = accountValues;
            this.models = modelValues;
            this.focusId = focusValue;
        }

        ArrayList<ProviderAccount> getAccounts() {
            return this.accounts;
        }

        ArrayList<ModelDescriptor> getModels() {
            return this.models;
        }

        UUID getFocusId() {
            return this.focusId;
        }
    }
}
