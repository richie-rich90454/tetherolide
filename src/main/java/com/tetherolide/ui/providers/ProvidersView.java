package com.tetherolide.ui.providers;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.domain.ProviderDescriptor;
import com.tetherolide.provider.ProviderHealth;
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
import javafx.beans.property.ReadOnlyStringWrapper;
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
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.Callback;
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
public final class ProvidersView {

    private static final double COMPACT_WIDTH = 900;

    // Package-private so the extracted helper classes in this package can share them.
    final AppState state;
    private final ObservableList<String> accountNames = FXCollections.observableArrayList();
    private final ListView<String> accountList = new ListView<String>(accountNames);
    private final ArrayList<ProviderAccount> accounts = new ArrayList<ProviderAccount>();
    private final ArrayList<Integer> accountModelCounts = new ArrayList<Integer>();
    private final ObservableList<ModelDescriptor> modelRows = FXCollections.observableArrayList();
    private final TableView<ModelDescriptor> modelTable = new TableView<ModelDescriptor>(modelRows);
    private final ArrayList<ModelDescriptor> discoveredModels = new ArrayList<ModelDescriptor>();
    private final TextField modelSearch = new TextField();
    private final Label modelCountLabel = new Label("");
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
    private final Label formError = new Label("");
    private final VBox formHost = new VBox();
    final VBox accountContent = new VBox(8);
    private final VBox modelContent = new VBox(8);
    final EmptyState accountEmpty = new EmptyState("providers", "No accounts yet",
        "Add a provider account below to connect an inference endpoint.");
    private final EmptyState modelEmpty = new EmptyState("models", "No discovered models",
        "Select an account, then choose Discover models.");
    final Label status = new Label("");
    private final Label loading = new Label("Loading provider accounts...");
    private final Label detailName = new Label("No account selected");
    private final Label detailProvider = new Label("");
    private final Label detailEndpoint = new Label("");
    private final Label detailAuth = new Label("");
    private final Label detailModels = new Label("");
    private final Label detailHealth = Ui.status("");
    final Label accountStatus = Ui.status("");
    private final Button addButton = Ui.button("Add account", "primary-button", new AddHandler());
    private final Button signInButton = Ui.button("Start sign-in", "subtle-button",
        new SignInHandler());
    final Button discoverButton = Ui.button("Discover models", "subtle-button",
        new DiscoverHandler());
    private final Button healthButton = Ui.button("Check health", "subtle-button",
        new HealthHandler());
    final Button deleteButton = Ui.button("Delete account", "danger-button",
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
    private final ProviderAccountTasks tasks;

    public ProvidersView(AppState stateValue) {
        this.state = stateValue;
        this.tasks = new ProviderAccountTasks(this);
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
        tasks.refresh(null);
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
        formError.getStyleClass().add("status-error");
        formError.setWrapText(true);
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
        FocusSupport.install(healthButton, "Check the selected account endpoint");
        FocusSupport.install(deleteButton, "Delete the selected account");
        FocusSupport.install(ollamaButton, "Connect the local Ollama server");
        FocusSupport.install(lmStudioButton, "Connect the local LM Studio server");
        FocusSupport.install(localAiButton, "Connect the local LocalAI or llama.cpp server");
        FocusSupport.install(vllmButton, "Connect the local vLLM server");
        accountList.setId("providers-account-list");
        accountList.setAccessibleText("Configured provider accounts");
        accountList.setCellFactory(new AccountCellFactory());
        accountList.getSelectionModel().selectedIndexProperty().addListener(
            new AccountSelectionListener());
        accountStatus.setAccessibleRole(AccessibleRole.TEXT);
        detailHealth.setAccessibleRole(AccessibleRole.TEXT);
        modelSearch.getStyleClass().add("search-field");
        modelSearch.setId("providers-search");
        modelSearch.setPromptText("Search models");
        modelSearch.setAccessibleText("Search discovered models");
        modelSearch.textProperty().addListener(new SearchListener());
        modelCountLabel.getStyleClass().add("text-metadata");
        modelTable.setId("providers-model-table");
        modelTable.setAccessibleText("Models discovered for the selected account");
        modelTable.setPlaceholder(modelEmpty);
        modelTable.setColumnResizePolicy(
            TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        modelTable.setDisable(true);
        modelTable.getColumns().add(column("Model", 0, 240));
        modelTable.getColumns().add(column("Capabilities", 1, 170));
        modelTable.getColumns().add(column("Context", 2, 100));
        modelTable.getColumns().add(column("Availability", 3, 110));
        HBox searchRow = new HBox(8, modelSearch, Ui.spacer(), modelCountLabel);
        modelContent.getChildren().setAll(searchRow, modelTable);
    }

    private TableColumn<ModelDescriptor, String> column(String title, int field, double width) {
        TableColumn<ModelDescriptor, String> column =
            new TableColumn<ModelDescriptor, String>(title);
        column.setCellValueFactory(new ModelColumn(field));
        column.setPrefWidth(width);
        return column;
    }

    public Parent root() {
        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page");
        scroll.setFitToWidth(true);

        VBox inner = new VBox();
        inner.getStyleClass().add("page-inner");
        inner.setId("providers-workspace");
        inner.getChildren().add(new PageHeader("Providers",
            "Connect model services, manage credentials, and inspect available models.", null));

        VBox masterColumn = new VBox(12);
        masterColumn.getStyleClass().add("workspace-column");
        masterColumn.setId("providers-master");
        masterColumn.getChildren().add(new SectionCard("Accounts",
            "Select an account to inspect its configuration and models.", accountContent));

        VBox detailColumn = new VBox(12);
        detailColumn.getStyleClass().add("workspace-column");
        detailColumn.setId("providers-detail");
        detailColumn.getChildren().add(detailCard());
        detailColumn.getChildren().add(new SectionCard("Discovered models",
            "Search, sort and re-check what the selected account reports.", modelContent));

        HBox.setHgrow(detailColumn, Priority.ALWAYS);
        accountsWorkspace = new StackRow(16, masterColumn, detailColumn);
        inner.getChildren().add(accountsWorkspace.node());
        inner.getChildren().add(inspectorPane());
        inner.getChildren().add(status);

        scroll.setContent(inner);
        scroll.widthProperty().addListener(new WidthListener());
        accountsWorkspace.apply(scroll.getWidth());
        return scroll;
    }

    private SectionCard detailCard() {
        detailName.getStyleClass().add("section-heading");
        detailProvider.getStyleClass().add("label-muted");
        detailEndpoint.getStyleClass().add("text-mono");
        detailEndpoint.setWrapText(true);
        detailAuth.getStyleClass().add("chip");
        detailModels.getStyleClass().add("chip");
        HBox heading = new HBox(8, detailName, Ui.spacer(), detailAuth, detailModels);
        FlowPane actions = new FlowPane(8, 8, healthButton, discoverButton, signInButton,
            deleteButton);
        VBox content = new VBox(8, heading, detailProvider, detailEndpoint, detailHealth,
            accountStatus, actions);
        return new SectionCard("Account detail",
            "Endpoint, authentication and actions for the selected account.", content);
    }

    private TitledPane inspectorPane() {
        FlowPane runtimes = new FlowPane(8, 8, ollamaButton, lmStudioButton, localAiButton,
            vllmButton);
        VBox body = new VBox(10, new Label("Local runtime shortcuts"), runtimes,
            new Separator(), formHost);
        TitledPane inspector = new TitledPane("Connect an account", body);
        inspector.setId("providers-inspector");
        inspector.setExpanded(true);
        inspector.setAnimated(false);
        return inspector;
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
            if (needsRedirect()) {
                row = addFormRow(form, "Redirect URI", redirectUriField, row);
            }
            row = addFormRow(form, "Scopes", scopesField, row);
            row = addFormRow(form, "Device URL (optional)", deviceUrlField, row);
        } else {
            row = addFormRow(form, "API key", keyField, row);
        }
        form.add(formError, 0, row, 2, 1);
        row++;
        if (compactForm) {
            form.add(addButton, 0, row);
        } else {
            form.add(addButton, 1, row);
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
        return ProviderRows.isOAuthMode(mode);
    }

    private boolean needsRedirect() {
        String mode = authTypeBox.getSelectionModel().getSelectedItem();
        return mode == null || !"device-code".equals(mode);
    }

    /**
     * True when the page is narrow enough that fixed rows must stack vertically.
     * Package-private so it can be tested without starting JavaFX.
     */
    static boolean stacked(double width) {
        return width > 0 && width < COMPACT_WIDTH;
    }

    void setDependentBusy(boolean busy) {
        boolean noSelection = selectedAccountId() == null;
        signInButton.setDisable(busy || noSelection);
        discoverButton.setDisable(busy || noSelection);
        healthButton.setDisable(busy || noSelection);
        deleteButton.setDisable(busy || noSelection);
    }

    private void updateForm() {
        if (formHost.getChildren().size() > 0) {
            Node previous = formHost.getChildren().get(0);
            if (previous instanceof GridPane) {
                // Detach the reused fields before adopting them into the new grid.
                ((GridPane) previous).getChildren().clear();
            }
        }
        formHost.getChildren().setAll(form());
    }

    boolean submit(Runnable task) {
        try {
            background.execute(task);
            return true;
        } catch (RejectedExecutionException error) {
            Ui.setStatus(status, "Too many pending tasks; try again shortly.");
            return false;
        }
    }

    // Database reads stay off the JavaFX application thread.
    AccountSnapshot loadSnapshot(UUID focusValue) {
        ArrayList<ProviderAccount> found = new ArrayList<ProviderAccount>(
            state.getProviders().listAccounts());
        UUID focus = focusValue;
        if (focus == null && found.size() > 0) {
            focus = found.get(0).getId();
        }
        ArrayList<Integer> counts = new ArrayList<Integer>();
        ArrayList<ModelDescriptor> models = new ArrayList<ModelDescriptor>();
        for (int index = 0; index < found.size(); index++) {
            UUID id = found.get(index).getId();
            List<ModelDescriptor> accountModels = state.getProviders().models(id);
            counts.add(Integer.valueOf(accountModels.size()));
            if (id.equals(focus)) {
                models.addAll(accountModels);
            }
        }
        return new AccountSnapshot(found, counts, models, focus);
    }

    private UUID selectedAccountId() {
        int index = accountList.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= accounts.size()) {
            // why: nothing valid is selected in the account list.
            return null;
        }
        return accounts.get(index).getId();
    }

    private ProviderAccount selectedAccount() {
        int index = accountList.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= accounts.size()) {
            return null;
        }
        return accounts.get(index);
    }

    private int indexOfAccount(UUID id) {
        if (id == null) {
            return -1;
        }
        for (int index = 0; index < accounts.size(); index++) {
            if (id.equals(accounts.get(index).getId())) {
                return index;
            }
        }
        return -1;
    }

    private int modelCount(UUID id) {
        int index = indexOfAccount(id);
        if (index < 0 || index >= accountModelCounts.size()) {
            return -1;
        }
        return accountModelCounts.get(index).intValue();
    }

    private String providerName(String providerId) {
        List<ProviderDescriptor> profiles = state.getProviders().profiles();
        for (int index = 0; index < profiles.size(); index++) {
            ProviderDescriptor descriptor = profiles.get(index);
            if (descriptor.getId().equals(providerId)) {
                return descriptor.getDisplayName();
            }
        }
        return providerId;
    }

    void applySnapshot(AccountSnapshot snapshot) {
        accounts.clear();
        accounts.addAll(snapshot.getAccounts());
        accountModelCounts.clear();
        accountModelCounts.addAll(snapshot.getModelCounts());
        accountNames.clear();
        for (int index = 0; index < accounts.size(); index++) {
            accountNames.add(accounts.get(index).getDisplayName());
        }
        accountContent.getChildren().setAll(accounts.isEmpty() ? accountEmpty : accountList);
        UUID focus = snapshot.getFocusId();
        int selected = indexOfAccount(focus);
        applyingSnapshot = true;
        accountList.getSelectionModel().select(selected);
        applyingSnapshot = false;
        if (selected < 0) {
            discoveredModels.clear();
            refreshModelTable();
            modelTable.setDisable(true);
            showDetail(null);
        } else {
            showDetail(accounts.get(selected));
            applyModels(focus, snapshot.getModels());
        }
        setDependentBusy(false);
    }

    void applyModels(UUID accountId, ArrayList<ModelDescriptor> models) {
        if (accountId == null || !accountId.equals(selectedAccountId())) {
            return;
        }
        discoveredModels.clear();
        discoveredModels.addAll(models);
        int index = indexOfAccount(accountId);
        if (index >= 0) {
            while (accountModelCounts.size() <= index) {
                accountModelCounts.add(Integer.valueOf(-1));
            }
            accountModelCounts.set(index, Integer.valueOf(models.size()));
        }
        modelTable.setDisable(false);
        refreshModelTable();
        accountList.refresh();
        showDetail(selectedAccount());
    }

    private void refreshModelTable() {
        String query = modelSearch.getText() == null ? "" : modelSearch.getText();
        modelRows.clear();
        for (int index = 0; index < discoveredModels.size(); index++) {
            ModelDescriptor model = discoveredModels.get(index);
            if (ProviderRows.matches(model, query)) {
                modelRows.add(model);
            }
        }
        modelCountLabel.setText(modelRows.size() + " of " + discoveredModels.size());
        if (modelTable.getSortOrder().size() > 0) {
            modelTable.sort();
        }
    }

    private void showDetail(ProviderAccount account) {
        if (account == null) {
            detailName.setText("No account selected");
            detailProvider.setText("Add or select an account to see its configuration.");
            detailEndpoint.setText("");
            detailAuth.setText("No account");
            detailModels.setText(ProviderRows.modelCountText(-1));
            Ui.setStatus(detailHealth, "No account selected");
            Ui.setStatus(accountStatus, "");
            return;
        }
        detailName.setText(account.getDisplayName());
        detailProvider.setText(providerName(account.getProviderId()));
        String endpoint = account.getEndpoint();
        detailEndpoint.setText(endpoint == null || endpoint.length() == 0
            ? "Endpoint: provider default" : endpoint);
        detailAuth.setText(ProviderRows.authLabel(account.getAuthType()));
        detailModels.setText(ProviderRows.modelCountText(modelCount(account.getId())));
        ProviderHealth health = state.getProviders().lastHealth(account.getId());
        String healthText = ProviderRows.healthLine(account, health);
        if (ProviderRows.hasProblem(account)) {
            Ui.setStatusError(detailHealth, healthText);
        } else if (health != null && health.isHealthy()) {
            Ui.setStatusSuccess(detailHealth, healthText);
        } else {
            Ui.setStatus(detailHealth, healthText);
        }
        if (account.getAuthErrorKind().length() > 0) {
            Ui.setStatusError(accountStatus, "Authentication needs attention: "
                + ProviderRows.errorLabel(account.getAuthErrorKind()));
        } else if (account.getLastErrorKind().length() > 0) {
            Ui.setStatusError(accountStatus, "Last request failed: "
                + ProviderRows.errorLabel(account.getLastErrorKind()));
        } else if (account.getLastSuccessAt() > 0) {
            Ui.setStatusSuccess(accountStatus,
                "Last success " + ProviderRows.timestamp(account.getLastSuccessAt()));
        } else {
            Ui.setStatus(accountStatus, "No requests recorded yet.");
        }
    }

    private class AddHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String provider = providerBox.getSelectionModel().getSelectedItem();
            String mode = authTypeBox.getSelectionModel().getSelectedItem();
            String message = ProviderRows.validationMessage(provider, endpointField.getText(),
                mode, authorizeUrlField.getText(), tokenUrlField.getText(),
                clientIdField.getText(), redirectUriField.getText());
            if (message.length() > 0) {
                formError.setText(message);
                return;
            }
            formError.setText("");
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
            formError.setText("");
            updateForm();
        }
    }

    private class SearchListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source, String oldValue,
                            String newValue) {
            refreshModelTable();
        }
    }

    private class SignInHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            ProviderAccount account = selectedAccount();
            if (account == null) {
                Ui.setStatus(status, "Select an account first.");
                return;
            }
            String mode = account.getAuthType();
            if ("api-key".equals(mode) || "none".equals(mode)) {
                Ui.setStatus(accountStatus, "This account does not use an OAuth sign-in flow.");
                return;
            }
            signInButton.setDisable(true);
            Ui.setStatus(accountStatus, "Loading sign-in details in the background...");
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
            input.initOwner(window());
            ThemeManager.install(input, state);
            input.setTitle("Authorization code");
            input.setHeaderText("Paste the authorization code or the full redirect URL. "
                + "When the provider returns a state value it must match this request.");
            String pasted = input.showAndWait().orElse("");
            String code = authorizationCode(pasted);
            String returnedState = authorizationState(pasted);
            if (!stateMatches(stateValue, returnedState)) {
                signInButton.setDisable(false);
                Ui.setStatusError(accountStatus, "Sign-in rejected: the returned state does not "
                    + "match this authorization request.");
                return;
            }
            if (code.trim().length() == 0) {
                signInButton.setDisable(false);
                Ui.setStatus(accountStatus, "Sign-in canceled; no authorization code was entered.");
                return;
            }
            Ui.setStatus(accountStatus, "Exchanging the authorization code in the background...");
            if (!submit(new ExchangeTask(config, session, code.trim(), verifier))) {
                signInButton.setDisable(false);
            }
        } catch (Exception error) {
            signInButton.setDisable(false);
            Ui.setStatusError(accountStatus, "Could not start sign-in: " + error.getMessage());
        }
    }

    /** The pasted redirect URL may carry the code; a bare code is accepted too. */
    static String authorizationCode(String pasted) {
        String code = OAuthParameters.value(pasted, "code");
        if (code.length() > 0) {
            return code;
        }
        return pasted == null ? "" : pasted.trim();
    }

    static String authorizationState(String pasted) {
        return OAuthParameters.value(pasted, "state");
    }

    /** An empty returned state means the provider did not echo one; nothing to compare. */
    static boolean stateMatches(String expected, String returned) {
        return returned == null || returned.length() == 0 || returned.equals(expected);
    }

    private void showReadOnly(String title, String message) {
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        dialog.initOwner(window());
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
            // Reload on the worker thread; the posted handler never queries the database.
            tasks.refresh(this.id);
            Ui.setStatusSuccess(status, this.name + " connected; " + this.count
                + " model(s) discovered. Select a model to start chatting.");
        }
    }

    private class DiscoverHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            UUID id = selectedAccountId();
            if (id == null) {
                Ui.setStatus(status, "Select an account first.");
                return;
            }
            Ui.setStatus(accountStatus, "Discovering models in the background...");
            discoverButton.setDisable(true);
            if (!tasks.discover(id)) {
                discoverButton.setDisable(false);
            }
        }
    }

    private class HealthHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            UUID id = selectedAccountId();
            if (id == null) {
                Ui.setStatus(status, "Select an account first.");
                return;
            }
            healthButton.setDisable(true);
            Ui.setStatus(accountStatus, "Checking the endpoint in the background...");
            if (!submit(new HealthTask(id))) {
                healthButton.setDisable(false);
            }
        }
    }

    // The probe performs network and database work, so it stays off the FX thread.
    private class HealthTask implements Runnable {
        private final UUID id;

        HealthTask(UUID idValue) {
            this.id = idValue;
        }

        public void run() {
            ProviderHealth health = null;
            String error = null;
            try {
                health = state.getProviders().checkHealth(this.id);
            } catch (Exception failure) {
                error = failure.getMessage();
            }
            Platform.runLater(new HealthPosted(this.id, health, error));
        }
    }

    private class HealthPosted implements Runnable {
        private final UUID id;
        private final ProviderHealth health;
        private final String error;

        HealthPosted(UUID idValue, ProviderHealth healthValue, String errorValue) {
            this.id = idValue;
            this.health = healthValue;
            this.error = errorValue;
        }

        public void run() {
            healthButton.setDisable(selectedAccountId() == null);
            if (this.error != null) {
                Ui.setStatusError(accountStatus, "Health check failed: " + this.error);
                return;
            }
            if (this.health.isHealthy()) {
                Ui.setStatusSuccess(accountStatus, "Health check passed.");
            } else {
                Ui.setStatusError(accountStatus, "Health check reported "
                    + this.health.getState() + ": " + this.health.getMessage());
            }
            tasks.refresh(this.id);
        }
    }

    private class DeleteHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            ProviderAccount account = selectedAccount();
            if (account == null) {
                Ui.setStatus(status, "Select an account first.");
                return;
            }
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
            if (!tasks.delete(id)) {
                deleteButton.setDisable(false);
            }
        }
    }

    private Window window() {
        return accountList.getScene() == null ? null : accountList.getScene().getWindow();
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
                formError.setText("Could not add the account: " + this.error);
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
            nameField.clear();
            Ui.setStatusSuccess(status, "Added " + this.account.getDisplayName() + ".");
        }
    }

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
                Ui.setStatus(accountStatus, "Starting device sign-in...");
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
            Ui.setStatusError(accountStatus, "Could not start sign-in: " + this.error);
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
            signInButton.setDisable(selectedAccountId() == null);
            if (error == null) {
                Ui.setStatusSuccess(accountStatus,
                    "Sign-in complete. Tokens are stored by reference.");
            } else {
                Ui.setStatusError(accountStatus, "Sign-in failed: " + error);
            }
        }
    }

    private class AccountSelectionListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source, Number oldValue,
                            Number newValue) {
            if (applyingSnapshot) {
                return;
            }
            ProviderAccount account = selectedAccount();
            discoveredModels.clear();
            refreshModelTable();
            showDetail(account);
            setDependentBusy(false);
            if (account != null) {
                tasks.loadModels(account.getId());
            } else {
                modelTable.setDisable(true);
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

    /** Rich account row: display name, provider and endpoint, state and model count. */
    private class AccountCell extends ListCell<String> {

        private final Label name = new Label();
        private final Label provider = new Label();
        private final Label stateLine = new Label();
        private final VBox layout = new VBox(2, name, provider, stateLine);

        AccountCell() {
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
                return;
            }
            ProviderAccount account = accounts.get(index);
            int count = index < accountModelCounts.size()
                ? accountModelCounts.get(index).intValue() : -1;
            name.setText(account.getDisplayName());
            provider.setText(ProviderRows.providerLine(account));
            stateLine.setText(ProviderRows.stateLine(account, count));
            stateLine.getStyleClass().remove("status-error");
            if (ProviderRows.hasProblem(account)) {
                stateLine.getStyleClass().add("status-error");
            }
            setText(null);
            setGraphic(layout);
        }
    }

    private class AccountCellFactory implements Callback<ListView<String>, ListCell<String>> {
        public ListCell<String> call(ListView<String> list) {
            return new AccountCell();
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
