package com.tetherolide.ui.models;

import com.tetherolide.app.AppState;
import com.tetherolide.app.ProviderService;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.lab.ComparisonCost;
import com.tetherolide.lab.ComparisonDiff;
import com.tetherolide.lab.ComparisonEntry;
import com.tetherolide.lab.ComparisonExport;
import com.tetherolide.lab.ComparisonRequest;
import com.tetherolide.lab.ComparisonResult;
import com.tetherolide.lab.ComparisonSide;
import com.tetherolide.lab.ComparisonStore;
import com.tetherolide.lab.ModelLabService;
import com.tetherolide.lab.PromptPreset;
import com.tetherolide.lab.PromptPresetStore;
import com.tetherolide.lab.SideResult;
import com.tetherolide.provider.ProviderHealth;
import com.tetherolide.storage.AccountRepository;
import com.tetherolide.ui.accessibility.FocusSupport;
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
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.Callback;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class ModelsView {

    static final int FIRST = 0;
    static final int SECOND = 1;
    private static final int MAX_DIFF_ROWS = 200;
    static final int MAX_STORED_ROWS = 5;
    private static final double COMPACT_WIDTH = 900;

    final AppState state;
    private final ModelsTasks tasks = new ModelsTasks(this);
    private final TextField filter = new TextField();
    private final ObservableList<ModelDescriptor> models = FXCollections.observableArrayList();
    final ListView<ModelDescriptor> list = new ListView<ModelDescriptor>(models);
    final VBox listArea = new VBox(8);
    final VBox detailArea = new VBox(8);
    final VBox comparisonArea = new VBox(8);
    final VBox resultArea = new VBox(10);
    final EmptyState resultEmpty = new EmptyState("models", "No comparison yet",
        "Choose two models, enter a prompt and select Compare.");
    private final ObservableList<String> accountNames = FXCollections.observableArrayList();
    final ArrayList<ProviderAccount> accounts = new ArrayList<ProviderAccount>();
    final Map<String, ArrayList<ModelDescriptor>> modelsByAccount =
        new HashMap<String, ArrayList<ModelDescriptor>>();
    private final ComboBox<String> leftAccountChoice = new ComboBox<String>(accountNames);
    private final ComboBox<String> rightAccountChoice = new ComboBox<String>(accountNames);
    final ObservableList<String> leftOptions = FXCollections.observableArrayList();
    final ObservableList<String> rightOptions = FXCollections.observableArrayList();
    final ComboBox<String> leftChoice = new ComboBox<String>(leftOptions);
    final ComboBox<String> rightChoice = new ComboBox<String>(rightOptions);
    private final ComboBox<String> manualAccountChoice = new ComboBox<String>(accountNames);
    final TextField manualModelId = new TextField();
    final TextField manualDisplayName = new TextField();
    final Label manualStatus = Ui.status("");
    final Map<String, ModelDescriptor> byLabel = new HashMap<String, ModelDescriptor>();
    final TextArea prompt = new TextArea();
    final TextField presetName = new TextField();
    private final ObservableList<String> presetNames = FXCollections.observableArrayList();
    private final ComboBox<String> presetChoice = new ComboBox<String>(presetNames);
    final ArrayList<PromptPreset> presets = new ArrayList<PromptPreset>();
    final ComparisonStore comparisonStore;
    final VBox storedArea = new VBox(6);
    final ArrayList<ComparisonEntry> storedEntries = new ArrayList<ComparisonEntry>();
    final Label status = Ui.status("");
    // A bounded queue keeps repeated clicks from accumulating network work.
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("models"), new ThreadPoolExecutor.AbortPolicy());
    final Button compareButton;
    final Button savePresetButton;
    final Button addManualButton;
    final Button exportMarkdownButton;
    final Button exportJsonButton;
    final Button refreshCatalogButton = Ui.button("Refresh", "subtle-button",
        tasks.new RefreshCatalogHandler());
    final Button refreshHealthButton = Ui.button("Check health", "subtle-button",
        tasks.new RefreshHealthHandler());
    final Button importCatalogButton = Ui.button("Import catalog", "subtle-button",
        tasks.new ImportCatalogHandler());
    final Button applyMetadataButton = Ui.button("Apply metadata", "subtle-button",
        tasks.new ApplyMetadataHandler());
    private final ArrayList<StackRow> responsiveRows = new ArrayList<StackRow>();
    private final ArrayList<StackRow> resultRows = new ArrayList<StackRow>();
    ComparisonResult lastResult;
    ModelDescriptor lastFirstModel;
    ModelDescriptor lastSecondModel;
    private double currentWidth;
    final ModelDetailsPanel details = new ModelDetailsPanel(this);

    public ModelsView(AppState stateValue) {
        this.state = stateValue;
        this.compareButton = Ui.button("Compare", "primary-button", tasks.new CompareHandler());
        this.savePresetButton = Ui.button("Save preset", "subtle-button", tasks.new SavePresetHandler());
        this.addManualButton = Ui.button("Add model", "primary-button", tasks.new AddManualModelHandler());
        this.exportMarkdownButton = Ui.button("Export Markdown", "subtle-button",
            tasks.new ExportMarkdownHandler());
        this.exportJsonButton = Ui.button("Export JSON", "subtle-button",
            tasks.new ExportJsonHandler());
        this.exportMarkdownButton.setDisable(true);
        this.exportJsonButton.setDisable(true);
        this.comparisonStore = new ComparisonStore(
            stateValue.getDataDirectory().resolve("comparisons.json"));

        FocusSupport.install(compareButton, "Compare the selected models");
        FocusSupport.install(savePresetButton, "Save the current prompt as a preset");
        FocusSupport.install(addManualButton, "Add a manually entered model to the catalog");
        configureCatalogControls();
        configureComparisonChoices();
        configurePromptControls();
        configureManualControls();

        resultArea.getChildren().add(resultEmpty);
        listArea.getChildren().setAll(Ui.muted("Loading model catalog..."));
        setCatalogLoading(true);
        submit(tasks.new LoadCatalogTask());
        submit(tasks.new LoadPresetsTask());
        submit(tasks.new LoadComparisonsTask());
    }

    private void configureCatalogControls() {
        filter.getStyleClass().add("text-field");
        filter.setPromptText("Filter model identifiers");
        filter.setAccessibleText("Filter the loaded model catalog by identifier");
        filter.textProperty().addListener(tasks.new FilterListener());
        list.setAccessibleText("Model catalog");
        list.setCellFactory(new ModelCellFactory());
        list.getSelectionModel().selectedItemProperty().addListener(tasks.new DetailListener());
    }

    private void configureComparisonChoices() {
        leftAccountChoice.getStyleClass().add("combo-box");
        rightAccountChoice.getStyleClass().add("combo-box");
        leftAccountChoice.setPromptText("First account");
        rightAccountChoice.setPromptText("Second account");
        leftAccountChoice.setAccessibleText("First account");
        rightAccountChoice.setAccessibleText("Second account");
        leftAccountChoice.valueProperty().addListener(tasks.new AccountListener(FIRST));
        rightAccountChoice.valueProperty().addListener(tasks.new AccountListener(SECOND));

        leftChoice.getStyleClass().add("combo-box");
        rightChoice.getStyleClass().add("combo-box");
        leftChoice.setPromptText("First model");
        rightChoice.setPromptText("Second model");
        leftChoice.setAccessibleText("First model");
        rightChoice.setAccessibleText("Second model");
        leftChoice.valueProperty().addListener(tasks.new ComparisonListener());
        rightChoice.valueProperty().addListener(tasks.new ComparisonListener());
    }

    private void configurePromptControls() {
        prompt.getStyleClass().add("text-area");
        prompt.setPromptText("Enter the prompt to send to both models");
        prompt.setAccessibleText("Prompt to send to both models");
        prompt.setPrefRowCount(5);
        prompt.setWrapText(true);
        presetName.getStyleClass().add("text-field");
        presetName.setPromptText("Preset name");
        presetName.setAccessibleText("Preset name");
        presetChoice.getStyleClass().add("combo-box");
        presetChoice.setPromptText("Saved presets");
        presetChoice.setAccessibleText("Saved prompt presets");
        presetChoice.valueProperty().addListener(tasks.new PresetSelectedListener());
        status.getStyleClass().add("label-muted");
        status.setAccessibleRole(AccessibleRole.TEXT);
        status.setWrapText(true);
    }

    private void configureManualControls() {
        manualAccountChoice.getStyleClass().add("combo-box");
        manualAccountChoice.setPromptText("Provider account");
        manualAccountChoice.setAccessibleText("Provider account for the manual model");
        manualModelId.getStyleClass().add("text-field");
        manualModelId.setPromptText("Model identifier");
        manualModelId.setAccessibleText("Model identifier");
        manualDisplayName.getStyleClass().add("text-field");
        manualDisplayName.setPromptText("Display name");
        manualDisplayName.setAccessibleText("Model display name");
        manualStatus.getStyleClass().add("label-muted");
        manualStatus.setAccessibleRole(AccessibleRole.TEXT);
        manualStatus.setWrapText(true);
    }

    public Parent root() {
        StackRow filterRow = row(8, filter, importCatalogButton, applyMetadataButton,
            refreshCatalogButton, refreshHealthButton);
        HBox.setHgrow(filter, Priority.ALWAYS);
        VBox catalogContent = new VBox(10, filterRow.node(), listArea);
        VBox.setVgrow(listArea, Priority.ALWAYS);
        SectionCard catalog = new SectionCard("Discovered models",
            "Grouped by provider account; filter by identifier", catalogContent);
        SectionCard manual = new SectionCard("Manual model entry",
            "Always available when a provider does not expose discovery", manualContent());
        SectionCard details = new SectionCard("Model details",
            "Capabilities reported by discovery", detailArea);
        SectionCard compare = new SectionCard("Live comparison",
            "Send one prompt to two account and model pairs and measure both sides.",
            comparisonContent());
        SectionCard results = new SectionCard("Comparison results",
            "Latency, tokens, errors and a bounded output preview for each side.",
            new VBox(12, resultArea, storedArea));

        VBox page = new VBox(18);
        page.getStyleClass().addAll("page", "page-inner");
        page.setMaxWidth(1100);
        page.setPadding(new Insets(24));
        page.getChildren().add(new PageHeader("Models",
            "Inspect discovered models and compare their capabilities and responses.", null));
        page.getChildren().add(catalog);
        page.getChildren().add(manual);
        page.getChildren().add(details);
        page.getChildren().add(compare);
        page.getChildren().add(results);
        page.getChildren().add(status);

        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setContent(page);
        scroll.widthProperty().addListener(tasks.new WidthListener());
        applyWidth(scroll.getWidth());
        return scroll;
    }

    private VBox comparisonContent() {
        VBox leftBox = new VBox(4, fieldLabel("First account", leftAccountChoice),
            leftAccountChoice, fieldLabel("First model", leftChoice), leftChoice);
        VBox rightBox = new VBox(4, fieldLabel("Second account", rightAccountChoice),
            rightAccountChoice, fieldLabel("Second model", rightChoice), rightChoice);
        HBox.setHgrow(leftBox, Priority.ALWAYS);
        HBox.setHgrow(rightBox, Priority.ALWAYS);
        StackRow choices = row(16, leftBox, rightBox);

        VBox promptBox = new VBox(4, fieldLabel("Prompt", prompt), prompt);
        StackRow presetRow = row(8, presetChoice, presetName, savePresetButton);
        VBox presetBox = new VBox(4, fieldLabel("Prompt presets", presetChoice), presetRow.node());
        StackRow actions = row(8, compareButton, exportMarkdownButton, exportJsonButton,
            Ui.button("Clear results", "ghost-button", tasks.new ClearResultsHandler()));
        return new VBox(12, choices.node(), promptBox, presetBox, actions.node(), comparisonArea);
    }

    private VBox manualContent() {
        StackRow manualRow = row(8, manualAccountChoice, manualModelId, manualDisplayName,
            addManualButton);
        HBox.setHgrow(manualModelId, Priority.ALWAYS);
        HBox.setHgrow(manualDisplayName, Priority.ALWAYS);
        return new VBox(8, manualRow.node(), manualStatus);
    }

    /**
     * Returns a user-facing problem with a manual entry, or null when it is valid.
     * Package-private so it can be tested without starting JavaFX.
     */
    static String manualEntryProblem(ProviderAccount account, String modelId, String displayName) {
        if (account == null) {
            return "Choose a provider account first.";
        }
        String trimmedId = modelId == null ? "" : modelId.trim();
        if (trimmedId.length() == 0) {
            return "Enter a model identifier.";
        }
        if (trimmedId.length() > 512) {
            return "Model identifier must be 512 characters or fewer.";
        }
        String trimmedName = displayName == null ? "" : displayName.trim();
        if (trimmedName.length() == 0) {
            return "Enter a display name.";
        }
        if (trimmedName.length() > 512) {
            return "Display name must be 512 characters or fewer.";
        }
        // why: the identifier and display name are valid.
        return null;
    }

    ProviderAccount selectedManualAccount() {
        int index = manualAccountChoice.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= accounts.size()) {
            // why: nothing valid is selected in the manual account choice.
            return null;
        }
        return accounts.get(index);
    }

    List<ModelDescriptor> modelsFor(ProviderAccount account) {
        ArrayList<ModelDescriptor> found = modelsByAccount.get(account.getId().toString());
        if (found == null) {
            return new ArrayList<ModelDescriptor>();
        }
        return found;
    }

    void refresh() {
        String firstAccount = leftAccountChoice.getValue();
        String secondAccount = rightAccountChoice.getValue();
        String manualAccount = manualAccountChoice.getValue();
        byLabel.clear();
        accountNames.clear();
        for (int index = 0; index < accounts.size(); index++) {
            accountNames.add(accountLabel(accounts.get(index)));
        }
        restoreAccount(leftAccountChoice, firstAccount);
        restoreAccount(rightAccountChoice, secondAccount);
        restoreAccount(manualAccountChoice, manualAccount);
        updateModelOptions(FIRST, leftChoice, leftOptions);
        updateModelOptions(SECOND, rightChoice, rightOptions);
        rebuildCatalog();
        details.showDetail(list.getSelectionModel().getSelectedItem());
        details.updateComparison();
    }

    private void restoreAccount(ComboBox<String> box, String previous) {
        if (previous != null && accountNames.contains(previous)) {
            box.setValue(previous);
        } else if (accountNames.size() > 0) {
            box.setValue(accountNames.get(0));
        } else {
            box.setValue(null);
        }
    }

    private String accountLabel(ProviderAccount account) {
        return account.getDisplayName() + " (" + account.getProviderId() + ")";
    }

    private ProviderAccount selectedAccount(int side) {
        ComboBox<String> box = side == FIRST ? leftAccountChoice : rightAccountChoice;
        int index = box.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= accounts.size()) {
            // why: no account is selected on this side.
            return null;
        }
        return accounts.get(index);
    }

    ModelDescriptor selectedModel(int side) {
        ComboBox<String> box = side == FIRST ? leftChoice : rightChoice;
        String value = box.getValue();
        if (value == null) {
            // why: no model is selected on this side.
            return null;
        }
        return byLabel.get(value);
    }

    void updateModelOptions(int side, ComboBox<String> choice,
                                    ObservableList<String> options) {
        String previous = choice.getValue();
        options.clear();
        ProviderAccount account = selectedAccount(side);
        if (account != null) {
            List<ModelDescriptor> found = modelsFor(account);
            for (int index = 0; index < found.size(); index++) {
                ModelDescriptor model = found.get(index);
                String label = label(model);
                byLabel.put(label, model);
                if (matchesFilter(model)) {
                    options.add(label);
                }
            }
        }
        if (previous != null && options.contains(previous)) {
            choice.setValue(previous);
        } else {
            choice.setValue(null);
        }
    }

    private void rebuildCatalog() {
        models.clear();
        for (int index = 0; index < accounts.size(); index++) {
            List<ModelDescriptor> found = modelsFor(accounts.get(index));
            for (int modelIndex = 0; modelIndex < found.size(); modelIndex++) {
                ModelDescriptor model = found.get(modelIndex);
                byLabel.put(label(model), model);
                if (matchesFilter(model)) {
                    models.add(model);
                }
            }
        }
        listArea.getChildren().clear();
        if (models.size() == 0) {
            listArea.getChildren().add(new EmptyState("models", "No models discovered",
                "Add a provider account and run discovery to populate the catalog."));
        } else {
            listArea.getChildren().add(list);
        }
    }

    private Label fieldLabel(String text, Node control) {
        Label label = new Label(text);
        label.getStyleClass().add("label-muted");
        label.setLabelFor(control);
        return label;
    }

    /**
     * True when the page is narrow enough that fixed rows must stack vertically.
     * Package-private so it can be tested without starting JavaFX.
     */
    static boolean stacked(double width) {
        return width > 0 && width < COMPACT_WIDTH;
    }

    private StackRow row(double spacing, Node... children) {
        StackRow created = new StackRow(spacing, children);
        responsiveRows.add(created);
        created.apply(currentWidth);
        return created;
    }

    void applyWidth(double width) {
        currentWidth = width;
        for (int index = 0; index < responsiveRows.size(); index++) {
            responsiveRows.get(index).apply(width);
        }
        for (int index = 0; index < resultRows.size(); index++) {
            resultRows.get(index).apply(width);
        }
    }

    void setCatalogLoading(boolean busy) {
        compareButton.setDisable(busy);
        addManualButton.setDisable(busy);
        refreshHealthButton.setDisable(busy);
        importCatalogButton.setDisable(busy);
        applyMetadataButton.setDisable(busy);
    }

    private boolean matchesFilter(ModelDescriptor model) {
        return matchesFilter(filter.getText(), model.getId());
    }

    /**
     * Case-insensitive substring match between the filter text and a model id.
     * Package-private so it can be tested without starting JavaFX.
     */
    static boolean matchesFilter(String query, String modelId) {
        String text = query == null ? "" : query.toLowerCase();
        if (text.length() == 0) {
            return true;
        }
        String id = modelId == null ? "" : modelId.toLowerCase();
        return id.contains(text);
    }

    /**
     * One-line health label with the provider message when it is not healthy.
     * Package-private so it can be tested without starting JavaFX.
     */
    static String healthLabel(ProviderHealth health) {
        if (health == null) {
            return "unknown";
        }
        String message = health.getMessage() == null ? "" : health.getMessage();
        if (ProviderHealth.HEALTHY.equals(health.getState())) {
            return "healthy";
        }
        if (ProviderHealth.UNHEALTHY.equals(health.getState())) {
            return message.length() == 0 ? "unhealthy" : "unhealthy: " + message;
        }
        return message.length() == 0 ? "unknown" : "unknown: " + message;
    }

    /**
     * Normalized capability summary; only explicitly reported capabilities are
     * listed so an unknown value is never presented as support.
     * Package-private so it can be tested without starting JavaFX.
     */
    static String capabilitySummary(ModelCapabilities capabilities) {
        if (capabilities == null) {
            return "no capabilities reported";
        }
        ArrayList<String> parts = new ArrayList<String>();
        addCapability(parts, "streaming", capabilities.isStreaming(),
            capabilities.isStreamingKnown());
        addCapability(parts, "tools", capabilities.isTools(), capabilities.isToolsKnown());
        addCapability(parts, "structured output", capabilities.isStructuredOutput(),
            capabilities.isStructuredOutputKnown());
        addCapability(parts, "reasoning", capabilities.isReasoning(),
            capabilities.isReasoningKnown());
        addCapability(parts, "vision", capabilities.isVision(), capabilities.isVisionKnown());
        addCapability(parts, "prompt caching", capabilities.isPromptCaching(),
            capabilities.isPromptCachingKnown());
        addCapability(parts, "audio", capabilities.isAudio(), capabilities.isAudioKnown());
        addCapability(parts, "video", capabilities.isVideo(), capabilities.isVideoKnown());
        addCapability(parts, "document", capabilities.isDocument(),
            capabilities.isDocumentKnown());
        if (parts.size() == 0) {
            return "no capabilities reported";
        }
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < parts.size(); index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(parts.get(index));
        }
        return result.toString();
    }

    private static void addCapability(ArrayList<String> target, String name, boolean value,
                                      boolean known) {
        if (known && value) {
            target.add(name);
        }
    }

    ProviderHealth healthFor(ModelDescriptor model) {
        if (model == null || state.getProviders() == null) {
            // why: there is no model or provider service to ask for health.
            return null;
        }
        UUID accountId = accountId(model.getAccountId());
        return state.getProviders().lastHealth(accountId);
    }

    ProviderAccount accountFor(ModelDescriptor model) {
        UUID accountId = accountId(model == null ? null : model.getAccountId());
        if (accountId == null) {
            // why: the model has no usable account id.
            return null;
        }
        for (int index = 0; index < accounts.size(); index++) {
            if (accountId.equals(accounts.get(index).getId())) {
                return accounts.get(index);
            }
        }
        // why: no configured account matches the id.
        return null;
    }

    /**
     * Honest one-line labels for the per-account runtime state. Empty state is
     * reported as not recorded instead of being guessed.
     * Package-private so they can be tested without starting JavaFX.
     */
    static String lastErrorLabel(ProviderAccount account) {
        if (account == null || account.getLastErrorKind().length() == 0) {
            return "none recorded";
        }
        return account.getLastErrorKind() + " at " + timeLabel(account.getLastErrorAt());
    }

    static String lastSuccessLabel(ProviderAccount account) {
        if (account == null || account.getLastSuccessAt() <= 0L) {
            return "not recorded";
        }
        return timeLabel(account.getLastSuccessAt());
    }

    static String quotaLabel(ProviderAccount account) {
        if (account == null || account.getQuotaNote().length() == 0) {
            return "no quota note";
        }
        return account.getQuotaNote();
    }

    static String authLabel(ProviderAccount account) {
        if (account == null) {
            return "no auth activity recorded";
        }
        if (account.getAuthErrorKind().length() > 0) {
            return "error " + account.getAuthErrorKind() + " at "
                + timeLabel(account.getAuthErrorAt());
        }
        if (account.getAuthRefreshAt() > 0L) {
            return "refreshed at " + timeLabel(account.getAuthRefreshAt());
        }
        return "no auth activity recorded";
    }

    static String timeLabel(long epochMillis) {
        if (epochMillis <= 0L) {
            return "never";
        }
        return java.time.Instant.ofEpochMilli(epochMillis).toString();
    }

    private static UUID accountId(String value) {
        if (value == null || value.length() == 0) {
            // why: a blank value has no id.
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (RuntimeException invalid) {
            // why: the value is not a UUID.
            return null;
        }
    }

    String label(ModelDescriptor model) {
        return model.getProviderId() + " / " + model.getId();
    }

    String text(String raw) {
        if (raw == null || raw.length() == 0) {
            return "unknown";
        }
        return raw;
    }

    private String yesNo(boolean flag) {
        if (flag) {
            return "yes";
        }
        return "no";
    }



    ComparisonRequest buildRequest() {
        ProviderAccount firstAccount = selectedAccount(FIRST);
        ProviderAccount secondAccount = selectedAccount(SECOND);
        ModelDescriptor firstModel = selectedModel(FIRST);
        ModelDescriptor secondModel = selectedModel(SECOND);
        String promptText = prompt.getText();
        if (firstAccount == null || secondAccount == null) {
            Ui.setStatus(status, "Choose an account for each side first.");
            // why: a comparison needs an account on both sides.
            return null;
        }
        if (firstModel == null || secondModel == null) {
            Ui.setStatus(status, "Choose a model for each side first.");
            // why: a comparison needs a model on both sides.
            return null;
        }
        if (promptText == null || promptText.trim().length() == 0) {
            Ui.setStatus(status, "Enter a prompt first.");
            // why: a comparison needs a prompt.
            return null;
        }
        ComparisonSide firstSide = new ComparisonSide(firstAccount, firstModel.getId());
        ComparisonSide secondSide = new ComparisonSide(secondAccount, secondModel.getId());
        return new ComparisonRequest(firstSide, secondSide, promptText);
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

    void showResult(ComparisonResult result, ModelDescriptor firstModel,
                            ModelDescriptor secondModel) {
        resultArea.getChildren().clear();
        resultRows.clear();
        SideResult first = result.getFirst();
        SideResult second = result.getSecond();

        resultArea.getChildren().add(resultRow(16, columnHeader("First", first),
            columnHeader("Second", second)).node());
        resultArea.getChildren().add(metricRow("Latency",
            first.getLatencyMillis() + " ms", second.getLatencyMillis() + " ms").node());
        resultArea.getChildren().add(metricRow("Prompt tokens",
            Long.toString(promptTokens(first)), Long.toString(promptTokens(second))).node());
        resultArea.getChildren().add(metricRow("Completion tokens",
            Long.toString(completionTokens(first)),
            Long.toString(completionTokens(second))).node());
        resultArea.getChildren().add(metricRow("Total tokens",
            Long.toString(totalTokens(first)), Long.toString(totalTokens(second))).node());
        resultArea.getChildren().add(metricRow("Cached tokens",
            Long.toString(cachedTokens(first)), Long.toString(cachedTokens(second))).node());
        resultArea.getChildren().add(metricRow("Finish reason",
            text(first.getFinishReason()), text(second.getFinishReason())).node());
        resultArea.getChildren().add(metricRow("Estimated cost",
            ComparisonCost.estimate(firstModel, first.getUsage()).getLabel(),
            ComparisonCost.estimate(secondModel, second.getUsage()).getLabel()).node());
        if (first.getError().length() > 0 || second.getError().length() > 0) {
            resultArea.getChildren().add(metricRow("Error",
                text(first.getError()), text(second.getError())).node());
        }

        Label diffTitle = new Label("Output diff");
        diffTitle.getStyleClass().add("card-title");
        resultArea.getChildren().add(diffTitle);
        ArrayList<ComparisonDiff.DiffLine> lines =
            ComparisonDiff.diff(first.getOutput(), second.getOutput());
        int shown = Math.min(lines.size(), MAX_DIFF_ROWS);
        for (int index = 0; index < shown; index++) {
            resultArea.getChildren().add(diffRow(lines.get(index)).node());
        }
        if (lines.size() > shown) {
            resultArea.getChildren().add(
                Ui.muted("Diff truncated after " + MAX_DIFF_ROWS + " lines."));
        }
        if (shown == 0) {
            resultArea.getChildren().add(Ui.muted("No output to compare."));
        }
    }

    private StackRow resultRow(double spacing, Node first, Node second) {
        StackRow created = new StackRow(spacing, first, second);
        created.apply(this.currentWidth);
        this.resultRows.add(created);
        return created;
    }

    private VBox columnHeader(String title, SideResult side) {
        Label heading = new Label(title + " - " + text(side.getProviderId())
            + " / " + text(side.getModelId()));
        heading.getStyleClass().add("card-title");
        heading.setWrapText(true);
        Label state = Ui.muted(stateLabel(side));
        return new VBox(2, heading, state);
    }

    private StackRow metricRow(String name, String first, String second) {
        return resultRow(16, metricCell(name, first), metricCell(name, second));
    }

    private VBox metricCell(String name, String value) {
        Label number = new Label(value);
        number.getStyleClass().add("stat-value");
        number.setWrapText(true);
        Label caption = new Label(name);
        caption.getStyleClass().add("stat-label");
        return new VBox(2, number, caption);
    }

    private StackRow diffRow(ComparisonDiff.DiffLine line) {
        Label left = diffLabel(line.getLeftText(), line.isChanged());
        Label right = diffLabel(line.getRightText(), line.isChanged());
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);
        left.setMaxWidth(Double.MAX_VALUE);
        right.setMaxWidth(Double.MAX_VALUE);
        return resultRow(16, left, right);
    }

    private Label diffLabel(String text, boolean changed) {
        Label label = new Label(changed ? "~ " + text : "  " + text);
        label.setWrapText(true);
        label.getStyleClass().add("list-title");
        label.getStyleClass().add(changed ? "diff-changed" : "diff-same");
        return label;
    }

    private static long promptTokens(SideResult side) {
        return side.getUsage() == null ? 0L : side.getUsage().getPromptTokens();
    }

    private static long completionTokens(SideResult side) {
        return side.getUsage() == null ? 0L : side.getUsage().getCompletionTokens();
    }

    private static long cachedTokens(SideResult side) {
        return side.getUsage() == null ? 0L : side.getUsage().getCachedTokens();
    }

    private static long totalTokens(SideResult side) {
        return side.getUsage() == null ? 0L : side.getUsage().getTotalTokens();
    }

    private String stateLabel(SideResult side) {
        if (side.isCancelled()) {
            return "canceled";
        }
        if (side.getError().length() > 0) {
            return "error";
        }
        if (side.isCompleted()) {
            return "completed";
        }
        return "incomplete";
    }

    void applyPresets(List<PromptPreset> loaded) {
        presets.clear();
        for (int index = 0; index < loaded.size(); index++) {
            presets.add(loaded.get(index));
        }
        presetNames.clear();
        for (int index = 0; index < presets.size(); index++) {
            presetNames.add(presets.get(index).getName());
        }
    }

    void applyFilterInMemory() {
        rebuildCatalog();
        updateModelOptions(FIRST, leftChoice, leftOptions);
        updateModelOptions(SECOND, rightChoice, rightOptions);
        details.showDetail(list.getSelectionModel().getSelectedItem());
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

    private class ModelCellFactory
            implements Callback<ListView<ModelDescriptor>, ListCell<ModelDescriptor>> {
        public ListCell<ModelDescriptor> call(ListView<ModelDescriptor> view) {
            return new ModelCell();
        }
    }

    private class ModelCell extends ListCell<ModelDescriptor> {

        @Override
        protected void updateItem(ModelDescriptor item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            Label title = new Label(text(item.getDisplayName()));
            title.getStyleClass().add("list-title");
            Label subtitle = new Label(item.getProviderId() + " / " + item.getId());
            subtitle.getStyleClass().add("list-subtitle");
            setGraphic(new VBox(2, title, subtitle));
            setText(null);
        }
    }
}
