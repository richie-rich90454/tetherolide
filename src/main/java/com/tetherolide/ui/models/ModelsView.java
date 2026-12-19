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

public class ModelsView {

    private static final int FIRST = 0;
    private static final int SECOND = 1;
    private static final int MAX_DIFF_ROWS = 200;
    private static final int MAX_STORED_ROWS = 5;
    private static final double COMPACT_WIDTH = 900;

    private final AppState state;
    private final TextField filter = new TextField();
    private final ObservableList<ModelDescriptor> models = FXCollections.observableArrayList();
    private final ListView<ModelDescriptor> list = new ListView<ModelDescriptor>(models);
    private final VBox listArea = new VBox(8);
    private final VBox detailArea = new VBox(8);
    private final VBox comparisonArea = new VBox(8);
    private final VBox resultArea = new VBox(10);
    private final EmptyState resultEmpty = new EmptyState("models", "No comparison yet",
        "Choose two models, enter a prompt and select Compare.");
    private final ObservableList<String> accountNames = FXCollections.observableArrayList();
    private final ArrayList<ProviderAccount> accounts = new ArrayList<ProviderAccount>();
    private final Map<String, ArrayList<ModelDescriptor>> modelsByAccount =
        new HashMap<String, ArrayList<ModelDescriptor>>();
    private final ComboBox<String> leftAccountChoice = new ComboBox<String>(accountNames);
    private final ComboBox<String> rightAccountChoice = new ComboBox<String>(accountNames);
    private final ObservableList<String> leftOptions = FXCollections.observableArrayList();
    private final ObservableList<String> rightOptions = FXCollections.observableArrayList();
    private final ComboBox<String> leftChoice = new ComboBox<String>(leftOptions);
    private final ComboBox<String> rightChoice = new ComboBox<String>(rightOptions);
    private final ComboBox<String> manualAccountChoice = new ComboBox<String>(accountNames);
    private final TextField manualModelId = new TextField();
    private final TextField manualDisplayName = new TextField();
    private final Label manualStatus = Ui.status("");
    private final Map<String, ModelDescriptor> byLabel = new HashMap<String, ModelDescriptor>();
    private final TextArea prompt = new TextArea();
    private final TextField presetName = new TextField();
    private final ObservableList<String> presetNames = FXCollections.observableArrayList();
    private final ComboBox<String> presetChoice = new ComboBox<String>(presetNames);
    private final ArrayList<PromptPreset> presets = new ArrayList<PromptPreset>();
    private final ComparisonStore comparisonStore;
    private final VBox storedArea = new VBox(6);
    private final ArrayList<ComparisonEntry> storedEntries = new ArrayList<ComparisonEntry>();
    private final Label status = Ui.status("");
    // A bounded queue keeps repeated clicks from accumulating network work.
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("models"), new ThreadPoolExecutor.AbortPolicy());
    private final Button compareButton;
    private final Button savePresetButton;
    private final Button addManualButton;
    private final Button exportMarkdownButton;
    private final Button exportJsonButton;
    private final Button refreshCatalogButton = Ui.button("Refresh", "subtle-button",
        new RefreshCatalogHandler());
    private final Button refreshHealthButton = Ui.button("Check health", "subtle-button",
        new RefreshHealthHandler());
    private final Button importCatalogButton = Ui.button("Import catalog", "subtle-button",
        new ImportCatalogHandler());
    private final Button applyMetadataButton = Ui.button("Apply metadata", "subtle-button",
        new ApplyMetadataHandler());
    private final ArrayList<StackRow> responsiveRows = new ArrayList<StackRow>();
    private final ArrayList<StackRow> resultRows = new ArrayList<StackRow>();
    private ComparisonResult lastResult;
    private ModelDescriptor lastFirstModel;
    private ModelDescriptor lastSecondModel;
    private double currentWidth;

    public ModelsView(AppState stateValue) {
        this.state = stateValue;
        this.compareButton = Ui.button("Compare", "primary-button", new CompareHandler());
        this.savePresetButton = Ui.button("Save preset", "subtle-button", new SavePresetHandler());
        this.addManualButton = Ui.button("Add model", "primary-button", new AddManualModelHandler());
        this.exportMarkdownButton = Ui.button("Export Markdown", "subtle-button",
            new ExportMarkdownHandler());
        this.exportJsonButton = Ui.button("Export JSON", "subtle-button",
            new ExportJsonHandler());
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
        submit(new LoadCatalogTask());
        submit(new LoadPresetsTask());
        submit(new LoadComparisonsTask());
    }

    private void configureCatalogControls() {
        filter.getStyleClass().add("text-field");
        filter.setPromptText("Filter model identifiers");
        filter.setAccessibleText("Filter the loaded model catalog by identifier");
        filter.textProperty().addListener(new FilterListener());
        list.setAccessibleText("Model catalog");
        list.setCellFactory(new ModelCellFactory());
        list.getSelectionModel().selectedItemProperty().addListener(new DetailListener());
    }

    private void configureComparisonChoices() {
        leftAccountChoice.getStyleClass().add("combo-box");
        rightAccountChoice.getStyleClass().add("combo-box");
        leftAccountChoice.setPromptText("First account");
        rightAccountChoice.setPromptText("Second account");
        leftAccountChoice.setAccessibleText("First account");
        rightAccountChoice.setAccessibleText("Second account");
        leftAccountChoice.valueProperty().addListener(new AccountListener(FIRST));
        rightAccountChoice.valueProperty().addListener(new AccountListener(SECOND));

        leftChoice.getStyleClass().add("combo-box");
        rightChoice.getStyleClass().add("combo-box");
        leftChoice.setPromptText("First model");
        rightChoice.setPromptText("Second model");
        leftChoice.setAccessibleText("First model");
        rightChoice.setAccessibleText("Second model");
        leftChoice.valueProperty().addListener(new ComparisonListener());
        rightChoice.valueProperty().addListener(new ComparisonListener());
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
        presetChoice.valueProperty().addListener(new PresetSelectedListener());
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
        scroll.widthProperty().addListener(new WidthListener());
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
            Ui.button("Clear results", "ghost-button", new ClearResultsHandler()));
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
        return null;
    }

    private ProviderAccount selectedManualAccount() {
        int index = manualAccountChoice.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= accounts.size()) {
            return null;
        }
        return accounts.get(index);
    }

    private List<ModelDescriptor> modelsFor(ProviderAccount account) {
        ArrayList<ModelDescriptor> found = modelsByAccount.get(account.getId().toString());
        if (found == null) {
            return new ArrayList<ModelDescriptor>();
        }
        return found;
    }

    private void refresh() {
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
        showDetail(list.getSelectionModel().getSelectedItem());
        updateComparison();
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
            return null;
        }
        return accounts.get(index);
    }

    private ModelDescriptor selectedModel(int side) {
        ComboBox<String> box = side == FIRST ? leftChoice : rightChoice;
        String value = box.getValue();
        if (value == null) {
            return null;
        }
        return byLabel.get(value);
    }

    private void updateModelOptions(int side, ComboBox<String> choice,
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

    private void applyWidth(double width) {
        currentWidth = width;
        for (int index = 0; index < responsiveRows.size(); index++) {
            responsiveRows.get(index).apply(width);
        }
        for (int index = 0; index < resultRows.size(); index++) {
            resultRows.get(index).apply(width);
        }
    }

    private void setCatalogLoading(boolean busy) {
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

    private ProviderHealth healthFor(ModelDescriptor model) {
        if (model == null || state.getProviders() == null) {
            return null;
        }
        UUID accountId = accountId(model.getAccountId());
        return state.getProviders().lastHealth(accountId);
    }

    private ProviderAccount accountFor(ModelDescriptor model) {
        UUID accountId = accountId(model == null ? null : model.getAccountId());
        if (accountId == null) {
            return null;
        }
        for (int index = 0; index < accounts.size(); index++) {
            if (accountId.equals(accounts.get(index).getId())) {
                return accounts.get(index);
            }
        }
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
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private String label(ModelDescriptor model) {
        return model.getProviderId() + " / " + model.getId();
    }

    private String text(String raw) {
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

    private String reported(boolean value, boolean known) {
        return known ? yesNo(value) : "unknown";
    }

    private HBox value(String name, String content) {
        Label key = new Label(name + ":");
        key.getStyleClass().add("list-subtitle");
        Label body = new Label(content);
        body.getStyleClass().add("list-title");
        body.setWrapText(true);
        HBox.setHgrow(body, Priority.ALWAYS);
        return new HBox(10, key, body);
    }

    private void showDetail(ModelDescriptor model) {
        detailArea.getChildren().clear();
        if (model == null) {
            detailArea.getChildren().add(new EmptyState("models", "No model selected",
                "Select a model from the catalog to inspect its capabilities."));
            return;
        }
        ModelCapabilities capabilities = model.getCapabilities();
        detailArea.getChildren().add(value("Identifier", text(model.getId())));
        detailArea.getChildren().add(value("Display name", text(model.getDisplayName())));
        detailArea.getChildren().add(value("Provider", text(model.getProviderId())));
        detailArea.getChildren().add(value("Context window",
            Long.toString(model.getContextWindow())));
        detailArea.getChildren().add(value("Input modalities", text(model.getInputModalities())));
        detailArea.getChildren().add(value("Output modalities", text(model.getOutputModalities())));
        detailArea.getChildren().add(value("Tokenizer", text(model.getTokenizerId())));
        detailArea.getChildren().add(value("Cache behavior", text(model.getCacheBehavior())));
        detailArea.getChildren().add(value("Input price / million",
            text(model.getInputPricePerMillion())));
        detailArea.getChildren().add(value("Output price / million",
            text(model.getOutputPricePerMillion())));
        detailArea.getChildren().add(value("Pricing currency", text(model.getPricingCurrency())));
        detailArea.getChildren().add(value("Availability", text(model.getAvailabilityStatus())));
        detailArea.getChildren().add(value("Provider health", healthLabel(healthFor(model))));
        ProviderAccount owner = accountFor(model);
        detailArea.getChildren().add(value("Account last error", lastErrorLabel(owner)));
        detailArea.getChildren().add(value("Account last success", lastSuccessLabel(owner)));
        detailArea.getChildren().add(value("Account quota note", quotaLabel(owner)));
        detailArea.getChildren().add(value("Account auth", authLabel(owner)));
        detailArea.getChildren().add(value("Capability summary",
            capabilitySummary(capabilities)));
        detailArea.getChildren().add(value("Streaming", reported(capabilities.isStreaming(),
            capabilities.isStreamingKnown())));
        detailArea.getChildren().add(value("Tools", reported(capabilities.isTools(),
            capabilities.isToolsKnown())));
        detailArea.getChildren().add(value("Structured output",
            reported(capabilities.isStructuredOutput(), capabilities.isStructuredOutputKnown())));
        detailArea.getChildren().add(value("Reasoning", reported(capabilities.isReasoning(),
            capabilities.isReasoningKnown())));
        detailArea.getChildren().add(value("Vision", reported(capabilities.isVision(),
            capabilities.isVisionKnown())));
        detailArea.getChildren().add(value("Prompt caching",
            reported(capabilities.isPromptCaching(), capabilities.isPromptCachingKnown())));
        detailArea.getChildren().add(value("Audio", reported(capabilities.isAudio(),
            capabilities.isAudioKnown())));
        detailArea.getChildren().add(value("Video", reported(capabilities.isVideo(),
            capabilities.isVideoKnown())));
        detailArea.getChildren().add(value("Document", reported(capabilities.isDocument(),
            capabilities.isDocumentKnown())));
        Label metadata = Ui.muted("Metadata: " + text(model.getMetadataJson()));
        metadata.setWrapText(true);
        detailArea.getChildren().add(metadata);
    }

    private void addCapabilityDifferences(ArrayList<String> differences,
            ModelCapabilities leftCaps, ModelCapabilities rightCaps) {
        addDifference(differences, "Streaming",
            reported(leftCaps.isStreaming(), leftCaps.isStreamingKnown()),
            reported(rightCaps.isStreaming(), rightCaps.isStreamingKnown()));
        addDifference(differences, "Tools", reported(leftCaps.isTools(), leftCaps.isToolsKnown()),
            reported(rightCaps.isTools(), rightCaps.isToolsKnown()));
        addDifference(differences, "Structured output",
            reported(leftCaps.isStructuredOutput(), leftCaps.isStructuredOutputKnown()),
            reported(rightCaps.isStructuredOutput(), rightCaps.isStructuredOutputKnown()));
        addDifference(differences, "Reasoning",
            reported(leftCaps.isReasoning(), leftCaps.isReasoningKnown()),
            reported(rightCaps.isReasoning(), rightCaps.isReasoningKnown()));
        addDifference(differences, "Vision", reported(leftCaps.isVision(), leftCaps.isVisionKnown()),
            reported(rightCaps.isVision(), rightCaps.isVisionKnown()));
        addDifference(differences, "Prompt caching",
            reported(leftCaps.isPromptCaching(), leftCaps.isPromptCachingKnown()),
            reported(rightCaps.isPromptCaching(), rightCaps.isPromptCachingKnown()));
        addDifference(differences, "Audio", reported(leftCaps.isAudio(), leftCaps.isAudioKnown()),
            reported(rightCaps.isAudio(), rightCaps.isAudioKnown()));
        addDifference(differences, "Video", reported(leftCaps.isVideo(), leftCaps.isVideoKnown()),
            reported(rightCaps.isVideo(), rightCaps.isVideoKnown()));
        addDifference(differences, "Document",
            reported(leftCaps.isDocument(), leftCaps.isDocumentKnown()),
            reported(rightCaps.isDocument(), rightCaps.isDocumentKnown()));
    }

    private void updateComparison() {
        comparisonArea.getChildren().clear();
        String leftValue = leftChoice.getValue();
        String rightValue = rightChoice.getValue();
        if (leftValue == null || rightValue == null) {
            comparisonArea.getChildren().add(Ui.muted("Select two models to compare."));
            return;
        }
        ModelDescriptor left = byLabel.get(leftValue);
        ModelDescriptor right = byLabel.get(rightValue);
        if (left == null || right == null) {
            comparisonArea.getChildren().add(Ui.muted(
                "The selected models are no longer available in the catalog."));
            return;
        }
        ArrayList<String> differences = new ArrayList<String>();
        addDifference(differences, "Provider", left.getProviderId(), right.getProviderId());
        addDifference(differences, "Context window",
            Long.toString(left.getContextWindow()), Long.toString(right.getContextWindow()));
        ModelCapabilities leftCaps = left.getCapabilities();
        ModelCapabilities rightCaps = right.getCapabilities();
        addCapabilityDifferences(differences, leftCaps, rightCaps);
        addDifference(differences, "Input modalities", text(left.getInputModalities()),
            text(right.getInputModalities()));
        addDifference(differences, "Output modalities", text(left.getOutputModalities()),
            text(right.getOutputModalities()));
        addDifference(differences, "Input price / million", text(left.getInputPricePerMillion()),
            text(right.getInputPricePerMillion()));
        if (differences.size() == 0) {
            comparisonArea.getChildren().add(
                Ui.muted("No reported differences between these models."));
            return;
        }
        for (int index = 0; index < differences.size(); index++) {
            Label row = new Label(differences.get(index));
            row.getStyleClass().add("list-title");
            row.setWrapText(true);
            comparisonArea.getChildren().add(row);
        }
    }

    private void addDifference(ArrayList<String> target, String name, String left, String right) {
        if (!left.equals(right)) {
            target.add(name + ": " + left + " vs " + right);
        }
    }

    private ComparisonRequest buildRequest() {
        ProviderAccount firstAccount = selectedAccount(FIRST);
        ProviderAccount secondAccount = selectedAccount(SECOND);
        ModelDescriptor firstModel = selectedModel(FIRST);
        ModelDescriptor secondModel = selectedModel(SECOND);
        String promptText = prompt.getText();
        if (firstAccount == null || secondAccount == null) {
            Ui.setStatus(status, "Choose an account for each side first.");
            return null;
        }
        if (firstModel == null || secondModel == null) {
            Ui.setStatus(status, "Choose a model for each side first.");
            return null;
        }
        if (promptText == null || promptText.trim().length() == 0) {
            Ui.setStatus(status, "Enter a prompt first.");
            return null;
        }
        ComparisonSide firstSide = new ComparisonSide(firstAccount, firstModel.getId());
        ComparisonSide secondSide = new ComparisonSide(secondAccount, secondModel.getId());
        return new ComparisonRequest(firstSide, secondSide, promptText);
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

    private void showResult(ComparisonResult result, ModelDescriptor firstModel,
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

    private void applyPresets(List<PromptPreset> loaded) {
        presets.clear();
        for (int index = 0; index < loaded.size(); index++) {
            presets.add(loaded.get(index));
        }
        presetNames.clear();
        for (int index = 0; index < presets.size(); index++) {
            presetNames.add(presets.get(index).getName());
        }
    }

    private void applyFilterInMemory() {
        rebuildCatalog();
        updateModelOptions(FIRST, leftChoice, leftOptions);
        updateModelOptions(SECOND, rightChoice, rightOptions);
        showDetail(list.getSelectionModel().getSelectedItem());
    }

    private class FilterListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            // Filtering runs against the already-loaded catalog, not the database.
            applyFilterInMemory();
        }
    }

    private class RefreshCatalogHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            Ui.setStatus(status, "Reloading the model catalog...");
            submit(new LoadCatalogTask());
        }
    }

    private ProviderAccount selectedImportAccount() {
        ProviderAccount owner = accountFor(list.getSelectionModel().getSelectedItem());
        if (owner != null) {
            return owner;
        }
        return selectedManualAccount();
    }

    private File chooseJsonFile(String title) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        Window window = list.getScene() == null ? null : list.getScene().getWindow();
        return chooser.showOpenDialog(window);
    }

    private class ImportCatalogHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            ProviderAccount account = selectedImportAccount();
            if (account == null) {
                Ui.setStatus(status, "Select a provider account or model first.");
                return;
            }
            File file = chooseJsonFile("Import model catalog");
            if (file == null) {
                return;
            }
            importCatalogButton.setDisable(true);
            Ui.setStatus(status, "Importing model catalog...");
            if (!submit(new ImportCatalogTask(account, file.toPath()))) {
                importCatalogButton.setDisable(false);
            }
        }
    }

    private class ApplyMetadataHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            File file = chooseJsonFile("Apply community metadata");
            if (file == null) {
                return;
            }
            applyMetadataButton.setDisable(true);
            Ui.setStatus(status, "Applying community metadata...");
            if (!submit(new ApplyMetadataTask(file.toPath()))) {
                applyMetadataButton.setDisable(false);
            }
        }
    }

    private class ImportCatalogTask implements Runnable {

        private final ProviderAccount account;
        private final Path file;

        ImportCatalogTask(ProviderAccount accountValue, Path fileValue) {
            this.account = accountValue;
            this.file = fileValue;
        }

        public void run() {
            // Reading the file and writing models are disk I/O, never the FX thread.
            try {
                ProviderService.ImportResult result =
                    state.getProviders().importCatalog(this.account, this.file);
                Platform.runLater(new ImportCatalogFinished(result.summary(), null));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new ImportCatalogFinished(null,
                    message == null ? error.toString() : message));
            }
        }
    }

    private class ImportCatalogFinished implements Runnable {

        private final String summary;
        private final String error;

        ImportCatalogFinished(String summaryValue, String errorValue) {
            this.summary = summaryValue;
            this.error = errorValue;
        }

        public void run() {
            importCatalogButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(status, "Catalog import failed: " + this.error);
                return;
            }
            Ui.setStatusSuccess(status, "Catalog imported: " + this.summary);
            submit(new LoadCatalogTask());
        }
    }

    private class ApplyMetadataTask implements Runnable {

        private final Path file;

        ApplyMetadataTask(Path fileValue) {
            this.file = fileValue;
        }

        public void run() {
            // Overlay reads and model writes are disk I/O, never the FX thread.
            try {
                ProviderService.OverlayResult result =
                    state.getProviders().applyCommunityMetadata(this.file);
                Platform.runLater(new ApplyMetadataFinished(result.summary(), null));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new ApplyMetadataFinished(null,
                    message == null ? error.toString() : message));
            }
        }
    }

    private class ApplyMetadataFinished implements Runnable {

        private final String summary;
        private final String error;

        ApplyMetadataFinished(String summaryValue, String errorValue) {
            this.summary = summaryValue;
            this.error = errorValue;
        }

        public void run() {
            applyMetadataButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(status, "Metadata overlay failed: " + this.error);
                return;
            }
            Ui.setStatusSuccess(status, "Metadata applied: " + this.summary);
            submit(new LoadCatalogTask());
        }
    }

    private class RefreshHealthHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            ArrayList<ProviderAccount> snapshot = new ArrayList<ProviderAccount>();
            snapshot.addAll(accounts);
            if (snapshot.size() == 0) {
                Ui.setStatus(status, "Add a provider account before checking health.");
                return;
            }
            Ui.setStatus(status, "Checking provider health...");
            refreshHealthButton.setDisable(true);
            if (!submit(new CheckHealthTask(snapshot))) {
                refreshHealthButton.setDisable(false);
            }
        }
    }

    private class CheckHealthTask implements Runnable {

        private final ArrayList<ProviderAccount> targets;

        CheckHealthTask(ArrayList<ProviderAccount> snapshot) {
            this.targets = snapshot;
        }

        public void run() {
            // Health probes perform network I/O, so they never run on the JavaFX thread.
            String failure = null;
            for (int index = 0; index < targets.size(); index++) {
                try {
                    state.getProviders().checkHealth(targets.get(index).getId());
                } catch (Exception error) {
                    failure = error.getMessage() == null ? error.toString() : error.getMessage();
                }
            }
            Platform.runLater(new HealthChecked(failure));
        }
    }

    private class HealthChecked implements Runnable {

        private final String failure;

        HealthChecked(String message) {
            this.failure = message;
        }

        public void run() {
            refreshHealthButton.setDisable(false);
            if (failure != null) {
                Ui.setStatusError(status, "Health check failed: " + failure);
                return;
            }
            Ui.setStatusSuccess(status, "Provider health updated.");
            showDetail(list.getSelectionModel().getSelectedItem());
        }
    }

    private class DetailListener implements ChangeListener<ModelDescriptor> {
        public void changed(ObservableValue<? extends ModelDescriptor> source,
                            ModelDescriptor oldValue, ModelDescriptor newValue) {
            showDetail(newValue);
        }
    }

    private class ComparisonListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            updateComparison();
        }
    }

    private class AccountListener implements ChangeListener<String> {

        private final int side;

        AccountListener(int sideValue) {
            this.side = sideValue;
        }

        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            if (side == FIRST) {
                updateModelOptions(FIRST, leftChoice, leftOptions);
            } else {
                updateModelOptions(SECOND, rightChoice, rightOptions);
            }
        }
    }

    private class PresetSelectedListener implements ChangeListener<String> {
        public void changed(ObservableValue<? extends String> source,
                            String oldValue, String newValue) {
            if (newValue == null) {
                return;
            }
            for (int index = 0; index < presets.size(); index++) {
                PromptPreset preset = presets.get(index);
                if (newValue.equals(preset.getName())) {
                    prompt.setText(preset.getPrompt());
                    return;
                }
            }
        }
    }

    private class CompareHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            ComparisonRequest request = buildRequest();
            if (request == null) {
                return;
            }
            Ui.setStatus(status, "Comparing in the background...");
            compareButton.setDisable(true);
            ModelDescriptor firstModel = selectedModel(FIRST);
            ModelDescriptor secondModel = selectedModel(SECOND);
            if (!submit(new CompareTask(request, firstModel, secondModel))) {
                compareButton.setDisable(false);
            }
        }
    }

    private class SavePresetHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String name = presetName.getText();
            String body = prompt.getText();
            if (name == null || name.trim().length() == 0) {
                Ui.setStatus(status, "Enter a preset name first.");
                return;
            }
            if (body == null || body.trim().length() == 0) {
                Ui.setStatus(status, "Enter a prompt first.");
                return;
            }
            PromptPreset preset = new PromptPreset();
            preset.setName(name.trim());
            preset.setPrompt(body);
            ArrayList<PromptPreset> snapshot = new ArrayList<PromptPreset>();
            for (int index = 0; index < presets.size(); index++) {
                snapshot.add(presets.get(index));
            }
            int existing = -1;
            for (int index = 0; index < snapshot.size(); index++) {
                if (preset.getName().equals(snapshot.get(index).getName())) {
                    existing = index;
                }
            }
            if (existing >= 0) {
                snapshot.set(existing, preset);
            } else {
                snapshot.add(preset);
            }
            Ui.setStatus(status, "Saving preset in the background...");
            savePresetButton.setDisable(true);
            if (!submit(new SavePresetsTask(snapshot, preset.getName()))) {
                savePresetButton.setDisable(false);
            }
        }
    }

    private class ClearResultsHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            resultArea.getChildren().setAll(resultEmpty);
            Ui.setStatus(status, "Results cleared.");
        }
    }

    private class ExportMarkdownHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportLastResult(true);
        }
    }

    private class ExportJsonHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            exportLastResult(false);
        }
    }

    private void exportLastResult(boolean markdown) {
        if (lastResult == null) {
            Ui.setStatus(status, "Run a comparison first.");
            return;
        }
        String content = markdown
            ? ComparisonExport.toMarkdown(lastResult) : ComparisonExport.toJson(lastResult);
        String name = "comparison-" + System.currentTimeMillis()
            + (markdown ? ".md" : ".json");
        Path directory = state.getDataDirectory().resolve("exports");
        Ui.setStatus(status, "Exporting comparison...");
        submit(new ExportTask(directory, name, content));
    }

    private class ExportTask implements Runnable {

        private final Path directory;
        private final String name;
        private final String content;

        ExportTask(Path directoryValue, String nameValue, String contentValue) {
            this.directory = directoryValue;
            this.name = nameValue;
            this.content = contentValue;
        }

        public void run() {
            // File writes are disk I/O, so they stay off the JavaFX thread.
            try {
                Files.createDirectories(this.directory);
                Path target = this.directory.resolve(this.name);
                Files.write(target, this.content.getBytes(StandardCharsets.UTF_8));
                Platform.runLater(new ExportFinished(target.toString(), null));
            } catch (IOException error) {
                Platform.runLater(new ExportFinished(null, error.getMessage()));
            }
        }
    }

    private class ExportFinished implements Runnable {

        private final String path;
        private final String message;

        ExportFinished(String pathValue, String messageValue) {
            this.path = pathValue;
            this.message = messageValue;
        }

        public void run() {
            if (this.message != null) {
                Ui.setStatusError(status, "Export failed: " + this.message);
                return;
            }
            Ui.setStatusSuccess(status, "Exported to " + this.path);
        }
    }

    private class LoadComparisonsTask implements Runnable {
        public void run() {
            // Comparison history is disk I/O, so it stays off the JavaFX thread.
            try {
                List<ComparisonEntry> loaded = comparisonStore.load();
                Platform.runLater(new ComparisonsLoaded(loaded, null));
            } catch (IOException error) {
                Platform.runLater(new ComparisonsLoaded(null,
                    "Could not load comparisons: " + error.getMessage()));
            }
        }
    }

    private class SaveComparisonsTask implements Runnable {

        private final ComparisonResult result;

        SaveComparisonsTask(ComparisonResult resultValue) {
            this.result = resultValue;
        }

        public void run() {
            try {
                ComparisonEntry first = ComparisonEntry.fromSide(this.result.getFirst(),
                    this.result.getCreatedAt());
                ComparisonEntry second = ComparisonEntry.fromSide(this.result.getSecond(),
                    this.result.getCreatedAt());
                comparisonStore.append(first);
                List<ComparisonEntry> bounded = comparisonStore.append(second);
                Platform.runLater(new ComparisonsLoaded(bounded, null));
            } catch (IOException error) {
                Platform.runLater(new ComparisonsLoaded(null,
                    "Could not save comparison: " + error.getMessage()));
            }
        }
    }

    private class ComparisonsLoaded implements Runnable {

        private final List<ComparisonEntry> loaded;
        private final String message;

        ComparisonsLoaded(List<ComparisonEntry> loadedValue, String messageValue) {
            this.loaded = loadedValue;
            this.message = messageValue;
        }

        public void run() {
            if (this.loaded != null) {
                storedEntries.clear();
                storedEntries.addAll(this.loaded);
                renderStored();
            }
            if (this.message != null) {
                Ui.setStatusError(status, this.message);
            }
        }
    }

    private void renderStored() {
        storedArea.getChildren().clear();
        if (storedEntries.size() == 0) {
            storedArea.getChildren().add(Ui.muted("Stored comparisons: none yet."));
            return;
        }
        storedArea.getChildren().add(Ui.muted("Stored comparisons: "
            + storedEntries.size() + " (newest first, bounded history)"));
        int shown = 0;
        for (int index = storedEntries.size() - 1; index >= 0 && shown < MAX_STORED_ROWS;
             index--) {
            ComparisonEntry entry = storedEntries.get(index);
            Label line = new Label(entry.getModelId() + " - " + entry.getLatencyMillis()
                + " ms, " + entry.getTotalTokens() + " tokens, finish "
                + text(entry.getFinishReason()) + " at " + timeLabel(entry.getTimestamp()));
            line.getStyleClass().add("list-title");
            line.setWrapText(true);
            storedArea.getChildren().add(line);
            if (entry.getOutput().length() > 0) {
                Label preview = Ui.muted(shorten(entry.getOutput()));
                preview.setWrapText(true);
                storedArea.getChildren().add(preview);
            }
            shown++;
        }
    }

    private static String shorten(String text) {
        String single = text.replace('\n', ' ');
        return single.length() > 120 ? single.substring(0, 120) + "..." : single;
    }

    private class AddManualModelHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            ProviderAccount account = selectedManualAccount();
            String problem = manualEntryProblem(account, manualModelId.getText(),
                manualDisplayName.getText());
            if (problem != null) {
                Ui.setStatusError(manualStatus, problem);
                return;
            }
            ModelDescriptor model = new ModelDescriptor();
            model.setAccountId(account.getId().toString());
            model.setProviderId(account.getProviderId());
            model.setId(manualModelId.getText().trim());
            model.setDisplayName(manualDisplayName.getText().trim());
            model.setCapabilities(new ModelCapabilities());
            addManualButton.setDisable(true);
            Ui.setStatus(manualStatus, "Saving model...");
            if (!submit(new SaveManualModelTask(model))) {
                addManualButton.setDisable(false);
            }
        }
    }

    private class SaveManualModelTask implements Runnable {

        private final ModelDescriptor model;

        SaveManualModelTask(ModelDescriptor modelValue) {
            this.model = modelValue;
        }

        public void run() {
            // The repository write is disk I/O, so it never runs on the JavaFX thread.
            try {
                AccountRepository repository = new AccountRepository(state.getDatabase());
                repository.saveModel(this.model);
                Platform.runLater(new ManualModelSaved(this.model.getId(), null));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new ManualModelSaved(this.model.getId(),
                    message == null ? error.toString() : message));
            }
        }
    }

    private class ManualModelSaved implements Runnable {

        private final String modelId;
        private final String message;

        ManualModelSaved(String modelIdValue, String messageValue) {
            this.modelId = modelIdValue;
            this.message = messageValue;
        }

        public void run() {
            addManualButton.setDisable(false);
            if (this.message != null) {
                Ui.setStatusError(manualStatus, "Could not save model: " + this.message);
                return;
            }
            manualModelId.clear();
            manualDisplayName.clear();
            Ui.setStatusSuccess(manualStatus, "Saved model: " + this.modelId);
            submit(new LoadCatalogTask());
        }
    }

    private class CompareTask implements Runnable {

        private final ComparisonRequest request;
        private final ModelDescriptor firstModel;
        private final ModelDescriptor secondModel;

        CompareTask(ComparisonRequest requestValue, ModelDescriptor firstModelValue,
                    ModelDescriptor secondModelValue) {
            this.request = requestValue;
            this.firstModel = firstModelValue;
            this.secondModel = secondModelValue;
        }

        public void run() {
            // Comparison blocks on provider I/O, so it never runs on the JavaFX thread.
            try {
                ModelLabService lab = state.getModelLab();
                ComparisonResult result = lab.compare(this.request);
                Platform.runLater(new ComparisonPosted(result, this.firstModel,
                    this.secondModel));
            } catch (Exception error) {
                String message = error.getMessage();
                if (message == null || message.length() == 0) {
                    message = error.getClass().getSimpleName();
                }
                Platform.runLater(new ComparisonFailed(message));
            }
        }
    }

    private class ComparisonPosted implements Runnable {

        private final ComparisonResult result;
        private final ModelDescriptor firstModel;
        private final ModelDescriptor secondModel;

        ComparisonPosted(ComparisonResult resultValue, ModelDescriptor firstModelValue,
                          ModelDescriptor secondModelValue) {
            this.result = resultValue;
            this.firstModel = firstModelValue;
            this.secondModel = secondModelValue;
        }

        public void run() {
            compareButton.setDisable(false);
            lastResult = this.result;
            lastFirstModel = this.firstModel;
            lastSecondModel = this.secondModel;
            exportMarkdownButton.setDisable(false);
            exportJsonButton.setDisable(false);
            showResult(this.result, this.firstModel, this.secondModel);
            Ui.setStatusSuccess(status, "Comparison complete.");
            submit(new SaveComparisonsTask(this.result));
        }
    }

    private class ComparisonFailed implements Runnable {

        private final String message;

        ComparisonFailed(String messageValue) {
            this.message = messageValue;
        }

        public void run() {
            compareButton.setDisable(false);
            Ui.setStatusError(status, "Comparison failed: " + this.message);
        }
    }

    // Account and model reads hit storage, so the catalog is loaded off the JavaFX thread.
    private class LoadCatalogTask implements Runnable {
        public void run() {
            try {
                List<ProviderAccount> found = state.getProviders().listAccounts();
                ArrayList<ProviderAccount> loadedAccounts = new ArrayList<ProviderAccount>();
                loadedAccounts.addAll(found);
                Map<String, ArrayList<ModelDescriptor>> loadedModels =
                    new HashMap<String, ArrayList<ModelDescriptor>>();
                for (int index = 0; index < loadedAccounts.size(); index++) {
                    ProviderAccount account = loadedAccounts.get(index);
                    ArrayList<ModelDescriptor> descriptors =
                        new ArrayList<ModelDescriptor>(state.getProviders().models(account.getId()));
                    loadedModels.put(account.getId().toString(), descriptors);
                }
                Platform.runLater(new CatalogPosted(loadedAccounts, loadedModels));
            } catch (Exception error) {
                String message = error.getMessage();
                Platform.runLater(new CatalogFailed(message == null ? error.toString() : message));
            }
        }
    }

    private class CatalogPosted implements Runnable {
        private final ArrayList<ProviderAccount> loadedAccounts;
        private final Map<String, ArrayList<ModelDescriptor>> loadedModels;

        CatalogPosted(ArrayList<ProviderAccount> accountValues,
                      Map<String, ArrayList<ModelDescriptor>> modelValues) {
            this.loadedAccounts = accountValues;
            this.loadedModels = modelValues;
        }

        public void run() {
            accounts.clear();
            accounts.addAll(this.loadedAccounts);
            modelsByAccount.clear();
            modelsByAccount.putAll(this.loadedModels);
            refresh();
            setCatalogLoading(false);
        }
    }

    private class CatalogFailed implements Runnable {
        private final String message;

        CatalogFailed(String value) {
            this.message = value;
        }

        public void run() {
            setCatalogLoading(false);
            listArea.getChildren().setAll(Ui.muted("Could not load the model catalog."));
            Ui.setStatusError(status, "Could not load the model catalog: " + this.message);
        }
    }

    private class LoadPresetsTask implements Runnable {
        public void run() {
            // Preset storage is disk I/O, so it stays off the JavaFX thread too.
            try {
                PromptPresetStore store = state.getPromptPresets();
                Platform.runLater(new PresetsLoaded(store.load(), null));
            } catch (IOException error) {
                Platform.runLater(new PresetsLoaded(null,
                    "Could not load presets: " + error.getMessage()));
            }
        }
    }

    private class PresetsLoaded implements Runnable {

        private final List<PromptPreset> loaded;
        private final String message;

        PresetsLoaded(List<PromptPreset> loadedValue, String messageValue) {
            this.loaded = loadedValue;
            this.message = messageValue;
        }

        public void run() {
            if (this.loaded != null) {
                applyPresets(this.loaded);
            }
            if (this.message != null) {
                Ui.setStatusError(status, this.message);
            } else {
                Ui.setStatus(status, "");
            }
        }
    }

    private class SavePresetsTask implements Runnable {

        private final ArrayList<PromptPreset> snapshot;
        private final String name;

        SavePresetsTask(ArrayList<PromptPreset> snapshotValue, String nameValue) {
            this.snapshot = snapshotValue;
            this.name = nameValue;
        }

        public void run() {
            // The combo updates only after a successful write, so failures keep the old list.
            try {
                PromptPresetStore store = state.getPromptPresets();
                store.save(this.snapshot);
                Platform.runLater(new PresetsSaved(this.snapshot, this.name, null));
            } catch (IOException error) {
                Platform.runLater(new PresetsSaved(null, this.name,
                    "Could not save preset: " + error.getMessage()));
            }
        }
    }

    private class PresetsSaved implements Runnable {

        private final List<PromptPreset> saved;
        private final String name;
        private final String message;

        PresetsSaved(List<PromptPreset> savedValue, String nameValue, String messageValue) {
            this.saved = savedValue;
            this.name = nameValue;
            this.message = messageValue;
        }

        public void run() {
            savePresetButton.setDisable(false);
            if (this.saved != null) {
                applyPresets(this.saved);
                Ui.setStatusSuccess(status, "Saved preset: " + this.name);
            } else {
                Ui.setStatusError(status, this.message);
            }
        }
    }

    private class WidthListener implements ChangeListener<Number> {
        public void changed(ObservableValue<? extends Number> source,
                            Number oldValue, Number newValue) {
            applyWidth(newValue.doubleValue());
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
