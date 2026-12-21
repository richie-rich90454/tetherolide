package com.tetherolide.ui.models;

import com.tetherolide.app.AppState;
import com.tetherolide.domain.ModelCapabilities;
import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.lab.ComparisonEntry;
import com.tetherolide.lab.ComparisonRequest;
import com.tetherolide.lab.ComparisonResult;
import com.tetherolide.lab.ComparisonStore;
import com.tetherolide.lab.PromptPreset;
import com.tetherolide.provider.ProviderHealth;
import com.tetherolide.ui.accessibility.FocusSupport;
import com.tetherolide.ui.components.DesignTokens;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javafx.animation.PauseTransition;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.EventHandler;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Model catalog workspace: a catalog table on the left, a details and
 * comparison inspector on the right, and bounded comparison history.
 * Behavior lives in {@link ModelCatalogController},
 * {@link ModelComparisonController}, {@link ModelInspectorController} and
 * {@link ModelsTasks}; this class owns the shared controls and wiring.
 */
public final class ModelsView {

    static final int FIRST = 0;
    static final int SECOND = 1;
    static final int MAX_STORED_ROWS = 5;
    static final int TABLE_ROWS = 8;
    static final int FILTER_DEBOUNCE_MILLIS = 150;

    /** Keyboard shortcut that moves focus between the catalog list and the details pane. */
    static final String FOCUS_SWITCH_SHORTCUT = "F6";

    final AppState state;
    final ModelsTasks tasks = new ModelsTasks(this);
    final TextField filter = new TextField();
    // why: rebuilding on every keystroke is wasteful; wait for a typing pause instead.
    final PauseTransition filterDebounce =
        new PauseTransition(Duration.millis(FILTER_DEBOUNCE_MILLIS));
    final ObservableList<ModelDescriptor> models = FXCollections.observableArrayList();
    final TableView<ModelDescriptor> list = new TableView<ModelDescriptor>(models);
    final VBox listArea = new VBox(8);
    final VBox detailArea = new VBox(8);
    final VBox comparisonArea = new VBox(8);
    final VBox resultArea = new VBox(10);
    final EmptyState resultEmpty = new EmptyState("models", "No comparison yet",
        "Choose two models, enter a prompt and select Compare.");
    final ObservableList<String> accountNames = FXCollections.observableArrayList();
    final ArrayList<ProviderAccount> accounts = new ArrayList<ProviderAccount>();
    final Map<String, ArrayList<ModelDescriptor>> modelsByAccount =
        new HashMap<String, ArrayList<ModelDescriptor>>();
    final ComboBox<String> leftAccountChoice = new ComboBox<String>(accountNames);
    final ComboBox<String> rightAccountChoice = new ComboBox<String>(accountNames);
    final ObservableList<String> leftOptions = FXCollections.observableArrayList();
    final ObservableList<String> rightOptions = FXCollections.observableArrayList();
    final ComboBox<String> leftChoice = new ComboBox<String>(leftOptions);
    final ComboBox<String> rightChoice = new ComboBox<String>(rightOptions);
    final ComboBox<String> manualAccountChoice = new ComboBox<String>(accountNames);
    final TextField manualModelId = new TextField();
    final TextField manualDisplayName = new TextField();
    final Label manualStatus = Ui.status("");
    final Map<String, ModelDescriptor> byLabel = new HashMap<String, ModelDescriptor>();
    final TextArea prompt = new TextArea();
    final TextField presetName = new TextField();
    final ObservableList<String> presetNames = FXCollections.observableArrayList();
    final ComboBox<String> presetChoice = new ComboBox<String>(presetNames);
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
    ComparisonResult lastResult;
    ModelDescriptor lastFirstModel;
    ModelDescriptor lastSecondModel;
    private double currentWidth;
    private SplitPane workspaceSplit;
    private TabPane detailTabs;
    final ModelDetailsPanel details = new ModelDetailsPanel(this);
    final ModelCatalogController catalog = new ModelCatalogController(this);
    final ModelComparisonController comparison = new ModelComparisonController(this);
    final ModelInspectorController inspector = new ModelInspectorController(this);

    public ModelsView(AppState stateValue) {
        this.state = stateValue;
        this.compareButton = Ui.button("Compare", "primary-button", tasks.new CompareHandler());
        this.savePresetButton = Ui.button("Save preset", "subtle-button",
            tasks.new SavePresetHandler());
        this.addManualButton = Ui.button("Add model", "primary-button",
            tasks.new AddManualModelHandler());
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
        filterDebounce.setOnFinished(tasks.new FilterDebounceHandler());
        filter.textProperty().addListener(tasks.new FilterListener());
        list.setAccessibleText("Model catalog");
        list.setPlaceholder(new EmptyState("models", "No models discovered",
            "Add a provider account and run discovery to populate the catalog."));
        list.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        list.getColumns().add(catalog.catalogColumn("Account", 0, 150));
        list.getColumns().add(catalog.catalogColumn("Model", 1, 220));
        list.getColumns().add(catalog.catalogColumn("Context", 2, 100));
        list.getColumns().add(catalog.catalogColumn("Capabilities", 3, 220));
        list.getColumns().add(catalog.catalogColumn("Health", 4, 160));
        list.setPrefHeight(DesignTokens.TABLE_ROW * TABLE_ROWS
            + DesignTokens.TABLE_HEADER_HEIGHT);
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
        prompt.setPrefRowCount(4);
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
        HBox filterRow = Ui.row(8, filter, refreshCatalogButton, refreshHealthButton);
        HBox.setHgrow(filter, Priority.ALWAYS);
        VBox catalogPane = new VBox(10, filterRow, listArea);
        VBox.setVgrow(listArea, Priority.ALWAYS);
        TitledPane inspector = new TitledPane("Add or import models",
            this.inspector.inspectorContent());
        inspector.setExpanded(false);
        catalogPane.getChildren().add(inspector);
        catalogPane.setId("models-catalog-pane");

        Tab detailsTab = new Tab("Details", this.inspector.detailsScroll());
        Tab compareTab = new Tab("Compare", this.comparison.comparisonScroll());
        detailTabs = new TabPane(detailsTab, compareTab);
        detailTabs.setAccessibleText("Model details and comparison");
        detailTabs.setId("models-detail-tabs");

        workspaceSplit = new SplitPane(catalogPane, detailTabs);
        workspaceSplit.setId("models-split");
        workspaceSplit.setDividerPositions(0.4);
        workspaceSplit.setPrefHeight(560);

        VBox page = new VBox(12);
        page.setId("models-workspace");
        page.getStyleClass().addAll("page", "page-inner");
        page.addEventFilter(KeyEvent.KEY_PRESSED, new FocusSwitchHandler());
        page.getChildren().add(new PageHeader("Models",
            "Inspect discovered models and compare their capabilities and responses.",
            null));
        page.getChildren().add(workspaceSplit);
        page.getChildren().add(status);
        VBox.setVgrow(workspaceSplit, Priority.ALWAYS);

        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setContent(page);
        scroll.widthProperty().addListener(tasks.new WidthListener());
        applyWidth(scroll.getWidth());
        return scroll;
    }

    /** The window dialogs and choosers opened from this view belong to. */
    Window ownerWindow() {
        return list.getScene() == null ? null : list.getScene().getWindow();
    }

    /** Moves focus between the catalog list and the first control of the details pane. */
    private final class FocusSwitchHandler implements EventHandler<KeyEvent> {
        public void handle(KeyEvent event) {
            if (event.getCode() != KeyCode.F6) {
                return;
            }
            event.consume();
            Node target;
            if (focusInside(listArea)) {
                target = firstFocusable(detailTabs);
                if (target == null) {
                    target = detailTabs;
                }
            } else {
                target = list;
            }
            target.requestFocus();
        }
    }

    private boolean focusInside(Node ancestor) {
        if (ancestor.getScene() == null) {
            return false;
        }
        Node owner = ancestor.getScene().getFocusOwner();
        return owner != null && isInside(ancestor, owner);
    }

    /** First enabled, visible, focus-traversable control under a parent, or null. */
    static Node firstFocusable(Parent parent) {
        if (isFocusable(parent)) {
            return parent;
        }
        List<Node> children = parent.getChildrenUnmodifiable();
        for (int index = 0; index < children.size(); index++) {
            Node child = children.get(index);
            if (isFocusable(child)) {
                return child;
            }
            if (child instanceof Parent) {
                Node found = firstFocusable((Parent) child);
                if (found != null) {
                    return found;
                }
            }
        }
        // why: nothing under this parent can take focus.
        return null;
    }

    private static boolean isFocusable(Node node) {
        return node.isFocusTraversable() && !node.isDisabled() && node.isVisible();
    }

    /** True when node is ancestor itself or one of its descendants. */
    static boolean isInside(Node ancestor, Node node) {
        Node current = node;
        while (current != null) {
            if (current == ancestor) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    void refresh() {
        catalog.reloadOptions();
        details.showDetail(list.getSelectionModel().getSelectedItem());
        details.updateComparison();
    }

    ProviderAccount selectedAccount(int side) {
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
        catalog.updateModelOptions(side, choice, options);
    }

    void applyFilterInMemory() {
        catalog.applyFilterInMemory();
    }

    void applyPresets(List<PromptPreset> loaded) {
        comparison.applyPresets(loaded);
    }

    ComparisonRequest buildRequest() {
        return comparison.buildRequest();
    }

    void showResult(ComparisonResult result, ModelDescriptor firstModel,
                    ModelDescriptor secondModel) {
        comparison.showResult(result, firstModel, secondModel);
    }

    ProviderAccount selectedManualAccount() {
        return inspector.selectedManualAccount();
    }

    Label fieldLabel(String text, Node control) {
        Label label = new Label(text);
        label.getStyleClass().add("label-muted");
        label.setLabelFor(control);
        return label;
    }

    StackRow row(double spacing, Node... children) {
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
        if (workspaceSplit != null) {
            workspaceSplit.setOrientation(
                ModelsText.stacked(width) ? Orientation.VERTICAL : Orientation.HORIZONTAL);
        }
    }

    void setCatalogLoading(boolean busy) {
        compareButton.setDisable(busy);
        addManualButton.setDisable(busy);
        refreshHealthButton.setDisable(busy);
        importCatalogButton.setDisable(busy);
        applyMetadataButton.setDisable(busy);
    }

    ProviderHealth healthFor(ModelDescriptor model) {
        if (model == null || state.getProviders() == null) {
            // why: there is no model or provider service to ask for health.
            return null;
        }
        return state.getProviders().lastHealth(ModelsText.accountId(model.getAccountId()));
    }

    ProviderAccount accountFor(ModelDescriptor model) {
        java.util.UUID accountId =
            ModelsText.accountId(model == null ? null : model.getAccountId());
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

    String text(String raw) {
        if (raw == null || raw.length() == 0) {
            return "unknown";
        }
        return raw;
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

    static String manualEntryProblem(ProviderAccount account, String modelId,
                                     String displayName) {
        return ModelsText.manualEntryProblem(account, modelId, displayName);
    }

    static boolean stacked(double width) {
        return ModelsText.stacked(width);
    }

    static boolean matchesFilter(String query, String modelId) {
        return ModelsText.matchesFilter(query, modelId);
    }

    static String healthLabel(ProviderHealth health) {
        return ModelsText.healthLabel(health);
    }

    static String capabilitySummary(ModelCapabilities capabilities) {
        return ModelsText.capabilitySummary(capabilities);
    }

    static String lastErrorLabel(ProviderAccount account) {
        return ModelsText.lastErrorLabel(account);
    }

    static String lastSuccessLabel(ProviderAccount account) {
        return ModelsText.lastSuccessLabel(account);
    }

    static String quotaLabel(ProviderAccount account) {
        return ModelsText.quotaLabel(account);
    }

    static String authLabel(ProviderAccount account) {
        return ModelsText.authLabel(account);
    }

    static String timeLabel(long epochMillis) {
        return ModelsText.timeLabel(epochMillis);
    }
}
