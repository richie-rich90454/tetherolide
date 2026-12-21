package com.tetherolide.ui.integrations;

import com.tetherolide.app.AppState;
import com.tetherolide.harness.HarnessDescriptor;
import com.tetherolide.mcp.McpManager;
import com.tetherolide.mcp.McpServerConfig;
import com.tetherolide.mcp.McpServerStatus;
import com.tetherolide.plugin.PluginDescriptor;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

/** Status and controls for optional harnesses, MCP servers and plugins. */
public final class IntegrationsView {

    static final double COMPACT_WIDTH = 900;

    /** Documented focus-switch key between the entry list and the detail pane. */
    public static final String FOCUS_SWITCH_SHORTCUT = "F6";

    final AppState state;
    private final McpManager mcp;
    private final McpDialogs dialogs = new McpDialogs(this);
    private final ObservableList<IntegrationEntry> entries =
        FXCollections.observableArrayList();
    private final ListView<IntegrationEntry> entryList = new ListView<IntegrationEntry>(entries);
    private final ArrayList<McpServerConfig> mcpConfigs = new ArrayList<McpServerConfig>();
    private final ArrayList<McpServerStatus> mcpStatuses = new ArrayList<McpServerStatus>();
    private final EntryErrors entryErrors = new EntryErrors();
    private final VBox detailHost = new VBox(10);
    private final IntegrationDetailPane detailPane = new IntegrationDetailPane(this);
    private final Label status = Ui.status("");
    private final Button addMcpButton = Ui.button("Add MCP server", "primary-button",
        new AddMcpHandler());
    private final Button refreshServersButton = Ui.button("Refresh", "subtle-button",
        new RefreshServersHandler());
    private final Button rescanButton = Ui.button("Rescan plugins", "subtle-button",
        new RescanHandler());
    private final MenuItem connectItem = new MenuItem("Connect");
    private final MenuItem testItem = new MenuItem("Test connection");
    private final MenuItem readResourceItem = new MenuItem("Read resource...");
    private final MenuItem runPromptItem = new MenuItem("Run prompt...");
    private final MenuItem removeItem = new MenuItem("Remove server...");
    private final MenuItem trustedKeysItem = new MenuItem("Trusted keys...");
    private final MenuButton moreMenu = new MenuButton("More");
    final PluginActionPanel pluginPanel = new PluginActionPanel(this);
    StackRow masterDetailStack;
    private ScrollPane detailScroll;
    private boolean loadingFirst;
    private boolean busy;

    public IntegrationsView(AppState stateValue) {
        this.state = stateValue;
        this.mcp = state.getMcp();
        entryList.setAccessibleText("Integrations: MCP servers, plugins and harnesses");
        entryList.setAccessibleHelp("Press " + FOCUS_SWITCH_SHORTCUT
            + " to move focus to the detail pane.");
        entryList.setCellFactory(new IntegrationEntryCell.Factory());
        entryList.getSelectionModel().selectedItemProperty()
            .addListener(new McpSelectionListener(this));
        status.getStyleClass().add("footer-hint");
        status.setAccessibleRole(AccessibleRole.TEXT);
        moreMenu.setAccessibleText("More integration actions");
        moreMenu.getItems().addAll(connectItem, testItem, readResourceItem, runPromptItem,
            new SeparatorMenuItem(), removeItem, new SeparatorMenuItem(), trustedKeysItem);
        connectItem.setOnAction(new ReconnectMcpHandler());
        testItem.setOnAction(new TestMcpHandler());
        readResourceItem.setOnAction(new ReadResourceHandler());
        runPromptItem.setOnAction(new RunPromptHandler());
        removeItem.setOnAction(new RemoveMcpHandler());
        trustedKeysItem.setOnAction(dialogs.trustedKeysHandler());
        loadingFirst = true;
        refreshEntries();
        setBusy(true);
        submit(new LoadMcpTask());
    }

    public Parent root() {
        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page");
        scroll.setFitToWidth(true);

        VBox inner = new VBox();
        inner.getStyleClass().add("page-inner");
        inner.getChildren().add(new PageHeader("Tools & integrations",
            "Use built-in tools, connect external services, and manage execution adapters.",
            null));

        VBox workspace = new VBox(10);
        workspace.setId("integrations-workspace");
        workspace.addEventFilter(KeyEvent.KEY_PRESSED, new FocusSwitchHandler());
        HBox toolbar = new HBox(8, addMcpButton, refreshServersButton, rescanButton,
            Ui.spacer(), moreMenu);
        toolbar.getStyleClass().add("tool-bar");
        entryList.setPrefHeight(340);
        detailScroll = new ScrollPane(detailHost);
        detailScroll.setId("integrations-detail");
        detailScroll.getStyleClass().add("page");
        detailScroll.setFitToWidth(true);
        detailScroll.setPrefViewportHeight(340);
        detailScroll.setAccessibleText("Integration detail");
        detailScroll.setAccessibleHelp("Press " + FOCUS_SWITCH_SHORTCUT
            + " to move focus to the integration list.");
        VBox listColumn = new VBox(8, entryList);
        listColumn.getStyleClass().add("workspace-column");
        VBox detailColumn = new VBox(8, detailScroll);
        detailColumn.getStyleClass().add("workspace-column");
        HBox.setHgrow(detailColumn, Priority.ALWAYS);
        masterDetailStack = new StackRow(16, listColumn, detailColumn);
        workspace.getChildren().addAll(toolbar, masterDetailStack.node());
        inner.getChildren().add(workspace);

        VBox runColumn = new VBox(8);
        runColumn.getStyleClass().add("workspace-column");
        runColumn.getChildren().add(Ui.heading("Run with an external harness"));
        runColumn.getChildren().add(Ui.muted(
            "Send a prompt to a configured adapter and stream bounded results."));
        runColumn.getChildren().add(new HarnessRunPanel(state).root());
        inner.getChildren().add(runColumn);

        inner.getChildren().add(status);
        Label workspacePath = new Label("Workspace: " + state.getWorkspace().toString());
        workspacePath.getStyleClass().add("footer-hint");
        inner.getChildren().add(workspacePath);

        scroll.setContent(inner);
        IntegrationsWidthListener widthListener = new IntegrationsWidthListener(this);
        scroll.widthProperty().addListener(widthListener);
        widthListener.apply(scroll.getWidth());
        return scroll;
    }

    String emptyDetailText() {
        if (loadingFirst) {
            return "Loading MCP servers...";
        }
        return "Select an item to see its configuration, capabilities and diagnostics.";
    }

    String entryError(IntegrationEntry entry) {
        return entry == null ? "" : entryErrors.get(entry.getKey());
    }

    void renderDetail() {
        IntegrationEntry entry = entryList.getSelectionModel().getSelectedItem();
        boolean hasMcp = entry != null && entry.getMcpConfig() != null;
        connectItem.setDisable(busy || !hasMcp);
        testItem.setDisable(busy || !hasMcp);
        readResourceItem.setDisable(busy || !hasMcp);
        runPromptItem.setDisable(busy || !hasMcp);
        removeItem.setDisable(busy || !hasMcp);
        trustedKeysItem.setDisable(busy);
        McpServerStatus current = selectedStatus();
        connectItem.setText(current != null && current.isConnected()
            ? "Reconnect" : "Connect");
        detailPane.render(detailHost, entry);
    }

    void refreshEntries() {
        String selectedKey = selectedKey();
        entries.clear();
        entries.add(IntegrationEntry.nativeTools());
        for (int index = 0; index < mcpConfigs.size(); index++) {
            McpServerConfig config = mcpConfigs.get(index);
            entries.add(IntegrationEntry.mcp(config, statusFor(config.getId())));
        }
        List<PluginDescriptor> plugins = state.getPlugins().getDescriptors();
        for (int index = 0; index < plugins.size(); index++) {
            PluginDescriptor descriptor = plugins.get(index);
            boolean running = state.getPlugins().isRunning(descriptor.getManifest().getId());
            entries.add(IntegrationEntry.plugin(descriptor,
                IntegrationEntry.pluginState(descriptor, running)));
        }
        List<HarnessDescriptor> harnesses = state.getHarnesses().descriptors();
        for (int index = 0; index < harnesses.size(); index++) {
            entries.add(IntegrationEntry.harness(harnesses.get(index)));
        }
        entries.add(IntegrationEntry.trust());
        selectKey(selectedKey);
        renderDetail();
    }

    private String selectedKey() {
        IntegrationEntry entry = entryList.getSelectionModel().getSelectedItem();
        return entry == null ? "" : entry.getKey();
    }

    private void selectKey(String key) {
        for (int index = 0; index < entries.size(); index++) {
            if (entries.get(index).getKey().equals(key)) {
                entryList.getSelectionModel().select(index);
                return;
            }
        }
        if (!entries.isEmpty()) {
            entryList.getSelectionModel().select(0);
        }
    }

    private McpServerStatus statusFor(String id) {
        for (int index = 0; index < mcpStatuses.size(); index++) {
            if (id.equals(mcpStatuses.get(index).getId())) {
                return mcpStatuses.get(index);
            }
        }
        // why: no handshake has been recorded for this server in this session.
        return null;
    }

    McpServerStatus selectedStatus() {
        McpServerConfig config = selectedMcp();
        if (config == null) {
            // why: no MCP server is selected.
            return null;
        }
        return statusFor(config.getId());
    }

    McpServerConfig selectedMcp() {
        IntegrationEntry entry = entryList.getSelectionModel().getSelectedItem();
        if (entry == null) {
            // why: nothing is selected in the master list.
            return null;
        }
        return entry.getMcpConfig();
    }

    void setBusy(boolean busyValue) {
        this.busy = busyValue;
        addMcpButton.setDisable(busyValue);
        refreshServersButton.setDisable(busyValue);
        rescanButton.setDisable(busyValue);
        moreMenu.setDisable(busyValue);
        renderDetail();
    }

    boolean isBusy() {
        return busy;
    }

    Label status() {
        return status;
    }

    boolean submit(Runnable task) {
        try {
            state.getExecutor().submit(task);
            return true;
        } catch (RejectedExecutionException error) {
            Ui.setStatusError(status, "Too many pending tasks; try again shortly.");
            return false;
        }
    }

    /** Shows a completed plugin action and re-reads the plugin list. */
    void reportSuccess(String message) {
        clearSelectedError();
        setBusy(false);
        Ui.setStatusSuccess(status, message);
        refreshEntries();
    }

    /** Keeps a plugin failure attached to the selected entry and re-reads the list. */
    void reportFailure(String message) {
        setSelectedError(message);
        setBusy(false);
        refreshEntries();
    }

    private void setSelectedError(String message) {
        IntegrationEntry entry = entryList.getSelectionModel().getSelectedItem();
        if (entry != null) {
            entryErrors.put(entry.getKey(), message);
        }
        Ui.setStatusError(status, message);
        renderDetail();
    }

    private void clearSelectedError() {
        IntegrationEntry entry = entryList.getSelectionModel().getSelectedItem();
        if (entry != null) {
            entryErrors.clear(entry.getKey());
        }
    }

    static String failureText(Exception error) {
        String message = error.getMessage();
        return message == null || message.length() == 0
            ? error.getClass().getSimpleName() : message;
    }

    Label fieldLabel(String text, Node control) {
        Label label = new Label(text);
        label.setLabelFor(control);
        return label;
    }

    /** The window dialogs opened from this view belong to. */
    Window ownerWindow() {
        return entryList.getScene() == null ? null : entryList.getScene().getWindow();
    }

    /**
     * Returns the first problem with an MCP server entry, or null when it is valid.
     * Package-private so it can be tested without starting JavaFX.
     */
    static String mcpConfigProblem(String idValue, String transportValue, String commandValue,
                                   String endpointValue, boolean trusted) {
        String id = idValue == null ? "" : idValue.trim();
        if (id.length() == 0) {
            return "Enter a server id.";
        }
        if (id.length() > 64 || !safeId(id)) {
            return "Server id must use 1-64 letters, digits, '-' or '_'.";
        }
        String transport = transportValue == null ? "stdio" : transportValue;
        boolean remote = "http".equals(transport) || "sse".equals(transport);
        String command = commandValue == null ? "" : commandValue.trim();
        String endpoint = endpointValue == null ? "" : endpointValue.trim();
        if (remote && endpoint.length() == 0) {
            return "Enter an endpoint for " + transport + " transport.";
        }
        if (!remote && command.length() == 0) {
            return "Enter a command for stdio transport.";
        }
        if (!trusted) {
            return "Acknowledge trust before saving this server.";
        }
        // why: the server configuration is valid.
        return null;
    }

    private static boolean safeId(String id) {
        for (int index = 0; index < id.length(); index++) {
            char current = id.charAt(index);
            boolean allowed = (current >= 'a' && current <= 'z')
                || (current >= 'A' && current <= 'Z')
                || (current >= '0' && current <= '9')
                || current == '-' || current == '_';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    /** Returns the first problem with a resource URI, or null when it is usable. */
    static String resourceUriProblem(String value) {
        String uri = value == null ? "" : value.trim();
        if (uri.length() == 0) {
            return "Enter a resource URI.";
        }
        if (uri.length() > 2048) {
            return "Resource URI is too long.";
        }
        for (int index = 0; index < uri.length(); index++) {
            char current = uri.charAt(index);
            if (Character.isISOControl(current) || Character.isWhitespace(current)) {
                return "Resource URI must not contain spaces or control characters.";
            }
        }
        // why: the resource URI is usable.
        return null;
    }

    /** Returns the first problem with a prompt name and arguments, or null. */
    static String promptProblem(String nameValue, String argumentsValue) {
        String name = nameValue == null ? "" : nameValue.trim();
        if (name.length() == 0) {
            return "Choose a prompt.";
        }
        if (name.length() > 128) {
            return "Prompt name is too long.";
        }
        for (int index = 0; index < name.length(); index++) {
            if (Character.isISOControl(name.charAt(index))) {
                return "Prompt name must not contain control characters.";
            }
        }
        String arguments = argumentsValue == null ? "" : argumentsValue.trim();
        if (arguments.length() == 0) {
            // why: no arguments is valid, there is nothing to parse.
            return null;
        }
        if (arguments.length() > 8192) {
            return "Prompt arguments are too large.";
        }
        if (arguments.charAt(0) != '{'
                || arguments.charAt(arguments.length() - 1) != '}') {
            return "Prompt arguments must be a JSON object.";
        }
        // why: the arguments object is valid.
        return null;
    }

    /**
     * True when the page is narrow enough that fixed rows must stack vertically.
     * Package-private so it can be tested without starting JavaFX.
     */
    static boolean stacked(double width) {
        return width > 0 && width < COMPACT_WIDTH;
    }

    private void applyStatuses(List<McpServerStatus> statuses) {
        mcpStatuses.clear();
        if (statuses != null) {
            mcpStatuses.addAll(statuses);
        }
        refreshEntries();
    }

    private void applyMcpConfigs(List<McpServerConfig> configs) {
        mcpConfigs.clear();
        if (configs != null) {
            mcpConfigs.addAll(configs);
        }
        refreshEntries();
    }

    /** F6 moves focus between the integration list and the detail pane. */
    private class FocusSwitchHandler implements EventHandler<KeyEvent> {

        public void handle(KeyEvent event) {
            if (event.getCode() != KeyCode.F6) {
                return;
            }
            event.consume();
            if (detailScroll != null && detailScroll.isFocusWithin()) {
                entryList.requestFocus();
            } else if (detailScroll != null) {
                detailScroll.requestFocus();
            }
        }
    }

    private class AddMcpHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            McpServerConfig config = dialogs.showMcpDialog();
            if (config == null) {
                return;
            }
            setBusy(true);
            Ui.setStatus(status, "Saving MCP server configuration...");
            if (!submit(new AddMcpTask(config))) {
                setBusy(false);
            }
        }
    }

    private class TestMcpHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            McpServerConfig config = selectedMcp();
            if (config == null) {
                Ui.setStatus(status, "Select an MCP server first.");
                return;
            }
            setBusy(true);
            Ui.setStatus(status, "Testing connectivity in the background...");
            if (!submit(new TestMcpTask(config))) {
                setBusy(false);
            }
        }
    }

    private class RemoveMcpHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            McpServerConfig config = selectedMcp();
            if (config == null) {
                Ui.setStatus(status, "Select an MCP server first.");
                return;
            }
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Remove the configuration for " + config.getId() + "?",
                ButtonType.OK, ButtonType.CANCEL);
            confirm.initOwner(ownerWindow());
            ThemeManager.install(confirm, state);
            confirm.setHeaderText("Its tools become unavailable until it is added again.");
            if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
                return;
            }
            setBusy(true);
            Ui.setStatus(status, "Removing MCP server configuration...");
            if (!submit(new RemoveMcpTask(config.getId()))) {
                setBusy(false);
            }
        }
    }

    private class ReconnectMcpHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            McpServerConfig config = selectedMcp();
            if (config == null) {
                Ui.setStatus(status, "Select an MCP server first.");
                return;
            }
            setBusy(true);
            Ui.setStatus(status, "Reconnecting in the background...");
            if (!submit(new ReconnectMcpTask(config.getId()))) {
                setBusy(false);
            }
        }
    }

    private class ReadResourceHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            McpServerConfig config = selectedMcp();
            if (config == null) {
                Ui.setStatus(status, "Select an MCP server first.");
                return;
            }
            String uri = dialogs.showReadResourceDialog();
            if (uri == null) {
                return;
            }
            setBusy(true);
            Ui.setStatus(status, "Reading the resource in the background...");
            if (!submit(new ReadResourceTask(config.getId(), uri))) {
                setBusy(false);
            }
        }
    }

    private class RunPromptHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            McpServerConfig config = selectedMcp();
            if (config == null) {
                Ui.setStatus(status, "Select an MCP server first.");
                return;
            }
            McpDialogs.PromptInput input = dialogs.showPromptDialog();
            if (input == null) {
                return;
            }
            setBusy(true);
            Ui.setStatus(status, "Running the prompt in the background...");
            if (!submit(new RunPromptTask(config.getId(), input.name, input.arguments))) {
                setBusy(false);
            }
        }
    }

    private class RefreshServersHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            setBusy(true);
            Ui.setStatus(status, "Reloading MCP server status...");
            if (!submit(new LoadStatusTask(true))) {
                setBusy(false);
            }
        }
    }

    private class RescanHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            rescanPlugins();
        }
    }

    void rescanPlugins() {
        setBusy(true);
        Ui.setStatus(status, "Reloading plugin manifests in the background...");
        if (!submit(new RescanTask())) {
            setBusy(false);
        }
    }

    private class LoadMcpTask implements Runnable {

        public void run() {
            try {
                Platform.runLater(new LoadMcpPosted(mcp.configs(), null));
            } catch (Exception error) {
                Platform.runLater(new LoadMcpPosted(null, failureText(error)));
            }
        }
    }

    private class LoadMcpPosted implements Runnable {

        private final List<McpServerConfig> configs;
        private final String error;

        LoadMcpPosted(List<McpServerConfig> values, String errorValue) {
            this.configs = values;
            this.error = errorValue;
        }

        public void run() {
            boolean first = loadingFirst;
            loadingFirst = false;
            if (this.error != null) {
                setSelectedError("Could not load MCP servers: " + this.error);
                setBusy(false);
                return;
            }
            applyMcpConfigs(this.configs);
            submit(new LoadStatusTask(first));
        }
    }

    private class LoadStatusTask implements Runnable {

        private final boolean clearBusy;

        LoadStatusTask(boolean value) {
            this.clearBusy = value;
        }

        public void run() {
            try {
                Platform.runLater(new StatusPosted(mcp.servers(), null, this.clearBusy));
            } catch (Exception error) {
                Platform.runLater(new StatusPosted(null, failureText(error), this.clearBusy));
            }
        }
    }

    private class StatusPosted implements Runnable {

        private final List<McpServerStatus> statuses;
        private final String error;
        private final boolean clearBusy;

        StatusPosted(List<McpServerStatus> values, String errorValue, boolean clearValue) {
            this.statuses = values;
            this.error = errorValue;
            this.clearBusy = clearValue;
        }

        public void run() {
            if (this.clearBusy) {
                setBusy(false);
            }
            if (this.error != null) {
                setSelectedError("Could not load MCP status; the list may be stale. "
                    + this.error);
                return;
            }
            applyStatuses(this.statuses);
        }
    }

    private class ReadResourceTask implements Runnable {

        private final String id;
        private final String uri;

        ReadResourceTask(String idValue, String uriValue) {
            this.id = idValue;
            this.uri = uriValue;
        }

        public void run() {
            try {
                String result = mcp.readResource(this.id, this.uri);
                Platform.runLater(new ResourceReadPosted(result, null));
            } catch (Exception error) {
                Platform.runLater(new ResourceReadPosted(null, failureText(error)));
            }
        }
    }

    private class ResourceReadPosted implements Runnable {

        private final String content;
        private final String error;

        ResourceReadPosted(String contentValue, String errorValue) {
            this.content = contentValue;
            this.error = errorValue;
        }

        public void run() {
            if (this.error != null) {
                setSelectedError("MCP resource read failed: " + this.error);
                setBusy(false);
                return;
            }
            clearSelectedError();
            setBusy(false);
            Ui.setStatusSuccess(status, "Resource read completed.");
            dialogs.showResultDialog("Resource content", this.content);
            submit(new LoadStatusTask(false));
        }
    }

    private class RunPromptTask implements Runnable {

        private final String id;
        private final String name;
        private final String arguments;

        RunPromptTask(String idValue, String nameValue, String argumentsValue) {
            this.id = idValue;
            this.name = nameValue;
            this.arguments = argumentsValue;
        }

        public void run() {
            try {
                String result = mcp.runPrompt(this.id, this.name, this.arguments);
                Platform.runLater(new PromptPosted(result, null));
            } catch (Exception error) {
                Platform.runLater(new PromptPosted(null, failureText(error)));
            }
        }
    }

    private class PromptPosted implements Runnable {

        private final String content;
        private final String error;

        PromptPosted(String contentValue, String errorValue) {
            this.content = contentValue;
            this.error = errorValue;
        }

        public void run() {
            if (this.error != null) {
                setSelectedError("MCP prompt failed: " + this.error);
                setBusy(false);
                return;
            }
            clearSelectedError();
            setBusy(false);
            Ui.setStatusSuccess(status, "Prompt completed.");
            dialogs.showResultDialog("Prompt result", this.content);
            submit(new LoadStatusTask(false));
        }
    }

    private class ReconnectMcpTask implements Runnable {

        private final String id;

        ReconnectMcpTask(String value) {
            this.id = value;
        }

        public void run() {
            try {
                boolean reconnected = mcp.reconnect(this.id);
                if (reconnected) {
                    Platform.runLater(new McpActionPosted(
                        "Reconnected " + this.id + ".", null));
                } else {
                    Platform.runLater(new McpActionPosted(null,
                        "Reconnect failed for " + this.id + "; see server status."));
                }
            } catch (Exception error) {
                Platform.runLater(new McpActionPosted(null, failureText(error)));
            }
        }
    }

    private class AddMcpTask implements Runnable {

        private final McpServerConfig config;

        AddMcpTask(McpServerConfig value) {
            this.config = value;
        }

        public void run() {
            try {
                mcp.addOrUpdate(this.config);
                Platform.runLater(new McpActionPosted("Saved configuration for "
                    + this.config.getId() + ". Not verified; use Test.", null));
            } catch (Exception error) {
                Platform.runLater(new McpActionPosted(null, failureText(error)));
            }
        }
    }

    private class TestMcpTask implements Runnable {

        private final McpServerConfig config;

        TestMcpTask(McpServerConfig value) {
            this.config = value;
        }

        public void run() {
            try {
                String result = mcp.test(this.config);
                Platform.runLater(new McpActionPosted(result, null));
            } catch (Exception error) {
                Platform.runLater(new McpActionPosted(null, failureText(error)));
            }
        }
    }

    private class RemoveMcpTask implements Runnable {

        private final String id;

        RemoveMcpTask(String value) {
            this.id = value;
        }

        public void run() {
            try {
                boolean removed = mcp.remove(this.id);
                if (removed) {
                    Platform.runLater(new McpActionPosted("Removed configuration for "
                        + this.id + ".", null));
                } else {
                    Platform.runLater(new McpActionPosted(null,
                        "Could not find configuration for " + this.id + "."));
                }
            } catch (Exception error) {
                Platform.runLater(new McpActionPosted(null, failureText(error)));
            }
        }
    }

    private class McpActionPosted implements Runnable {

        private final String message;
        private final String error;

        McpActionPosted(String messageValue, String errorValue) {
            this.message = messageValue;
            this.error = errorValue;
        }

        public void run() {
            if (this.error != null) {
                setSelectedError("MCP action failed: " + this.error);
                setBusy(false);
                return;
            }
            clearSelectedError();
            setBusy(false);
            Ui.setStatusSuccess(status, this.message);
            submit(new LoadMcpTask());
        }
    }

    private class RescanTask implements Runnable {

        public void run() {
            String errorText = null;
            try {
                state.getPlugins().refresh(state.getTools());
            } catch (Exception error) {
                errorText = failureText(error);
            }
            Platform.runLater(new RescanPosted(errorText));
        }
    }

    private class RescanPosted implements Runnable {

        private final String error;

        RescanPosted(String errorValue) {
            this.error = errorValue;
        }

        public void run() {
            if (this.error == null) {
                reportSuccess("Plugin manifests and tools were refreshed.");
            } else {
                reportFailure("Plugin action failed: " + this.error);
            }
        }
    }
}
