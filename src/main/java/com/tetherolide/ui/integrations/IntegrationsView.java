package com.tetherolide.ui.integrations;

import com.tetherolide.app.AppState;
import com.tetherolide.harness.CodexHarnessAdapter;
import com.tetherolide.harness.HarnessDescriptor;
import com.tetherolide.mcp.McpManager;
import com.tetherolide.mcp.McpServerConfig;
import com.tetherolide.plugin.PluginDescriptor;
import com.tetherolide.plugin.PluginManifest;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

/** Status and controls for optional harnesses, MCP servers and plugins. */
public final class IntegrationsView {

    private final AppState state;
    private final McpManager mcp;
    private final ObservableList<String> mcpNames = FXCollections.observableArrayList();
    private final ListView<String> mcpList = new ListView<String>(mcpNames);
    private final ArrayList<McpServerConfig> mcpConfigs = new ArrayList<McpServerConfig>();
    private final VBox pluginHost = new VBox(8);
    private final ArrayList<Button> pluginButtons = new ArrayList<Button>();
    private final Label status = Ui.status("");
    private final Button addMcpButton = Ui.button("Add MCP server", "primary-button",
        new AddMcpHandler());
    private final Button testMcpButton = Ui.button("Test", "subtle-button", new TestMcpHandler());
    private final Button removeMcpButton = Ui.button("Remove", "danger-button",
        new RemoveMcpHandler());
    private final Button rescanButton = Ui.button("Rescan plugins", "subtle-button",
        new RescanHandler());

    public IntegrationsView(AppState stateValue) {
        this.state = stateValue;
        this.mcp = state.getMcp();
        mcpList.setPrefHeight(160);
        status.getStyleClass().add("footer-hint");
        renderPlugins();
        submit(new LoadMcpTask());
    }

    public Parent root() {
        ScrollPane scroll = new ScrollPane();
        scroll.getStyleClass().add("page");
        scroll.setFitToWidth(true);

        VBox inner = new VBox();
        inner.getStyleClass().add("page-inner");
        inner.getChildren().add(new PageHeader("Tools & integrations",
            "Use built-in tools, connect external services, and manage execution adapters.", null));

        VBox executionColumn = new VBox(14);
        executionColumn.getStyleClass().add("workspace-column");
        executionColumn.getChildren().add(new SectionCard("Built-in tools",
            "Available in the native Tetherolide harness without an external account.",
            nativeContent()));
        executionColumn.getChildren().add(new SectionCard("Execution adapters",
            "Configured adapters can be selected for a run; configuration alone does not verify a live connection.",
            harnessContent()));

        VBox servicesColumn = new VBox(14);
        servicesColumn.getStyleClass().add("workspace-column");
        servicesColumn.getChildren().add(new SectionCard("MCP servers",
            "Manage local process and HTTP services, then test reachability.", mcpContent()));
        VBox pluginControls = new VBox(8, new HBox(8, rescanButton), pluginHost);
        servicesColumn.getChildren().add(new SectionCard("Plugins",
            "Review discovered plugin manifests and control eligible processes.", pluginControls));

        HBox toolsWorkspace = new HBox(16, executionColumn, servicesColumn);
        toolsWorkspace.getStyleClass().add("workspace-columns");
        HBox.setHgrow(executionColumn, Priority.ALWAYS);
        HBox.setHgrow(servicesColumn, Priority.ALWAYS);
        inner.getChildren().add(toolsWorkspace);

        VBox runColumn = new VBox(14);
        runColumn.getStyleClass().add("workspace-column");
        runColumn.getChildren().add(new SectionCard("Run with an external harness",
            "Send a prompt to a configured adapter and stream bounded results.",
            new HarnessRunPanel(state).root()));
        runColumn.getChildren().add(new SectionCard("Protocols and trust",
            "Review the execution and trust boundaries before enabling integrations.",
            trustContent()));
        inner.getChildren().add(runColumn);
        inner.getChildren().add(status);
        Label workspace = new Label("Workspace: " + state.getWorkspace().toString());
        workspace.getStyleClass().add("footer-hint");
        inner.getChildren().add(workspace);

        scroll.setContent(inner);
        return scroll;
    }

    private VBox nativeContent() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted(
            "The built-in Tetherolide harness runs locally and is independent of "
            + "every optional adapter listed below."));
        box.getChildren().add(Ui.muted(
            "Native tools: filesystem, terminal, git and search."));
        return box;
    }

    private VBox harnessContent() {
        VBox box = new VBox(8);
        List<HarnessDescriptor> descriptors = state.getHarnesses().descriptors();
        if (descriptors.isEmpty()) {
            box.getChildren().add(new EmptyState("integrations",
                "No external harnesses configured",
                "Set an executable path or server URL in Settings to register one."));
            return box;
        }
        for (int index = 0; index < descriptors.size(); index++) {
            box.getChildren().add(harnessRow(descriptors.get(index)));
        }
        return box;
    }

    private VBox harnessRow(HarnessDescriptor descriptor) {
        Label name = new Label(descriptor.getDisplayName());
        name.getStyleClass().add("list-title");
        HBox badges = new HBox(6, Ui.chip("v" + descriptor.getVersion()));
        if (descriptor.isExperimental()) {
            Label experimental = new Label("Experimental");
            experimental.getStyleClass().addAll("badge", "badge-experimental");
            badges.getChildren().add(experimental);
        }
        if (isPinned(descriptor)) {
            badges.getChildren().add(Ui.chip("Pinned interface"));
        }
        badges.getChildren().add(Ui.chip(
            descriptor.isAvailable() ? "Configured" : "Not configured"));

        Label detail = Ui.muted(descriptor.isAvailable()
            ? "Configured locally. Live behavior has not been verified."
            : "No executable or URL is set, so this adapter is inactive.");
        detail.getStyleClass().add("list-subtitle");
        VBox row = new VBox(6, new HBox(8, name, Ui.spacer(), badges), detail);
        row.getStyleClass().add("list-card");
        return row;
    }

    // Only the Codex interface declares a pinned version in the current registry.
    private boolean isPinned(HarnessDescriptor descriptor) {
        return CodexHarnessAdapter.PINNED_INTERFACE.equals(descriptor.getVersion());
    }

    private VBox mcpContent() {
        mcpList.setPlaceholder(new Label("No MCP servers configured."));
        HBox actions = new HBox(8, addMcpButton, testMcpButton, removeMcpButton);
        return new VBox(8, mcpList, actions);
    }

    private void applyMcpConfigs(List<McpServerConfig> configs) {
        mcpConfigs.clear();
        mcpConfigs.addAll(configs);
        mcpNames.clear();
        for (int index = 0; index < mcpConfigs.size(); index++) {
            McpServerConfig config = mcpConfigs.get(index);
            String name = config.getName().length() > 0 ? config.getName() : config.getId();
            mcpNames.add(name + " (" + config.getId() + ")");
        }
    }

    private McpServerConfig selectedMcp() {
        int index = mcpList.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= mcpConfigs.size()) {
            return null;
        }
        return mcpConfigs.get(index);
    }

    private void setBusy(boolean busy) {
        addMcpButton.setDisable(busy);
        testMcpButton.setDisable(busy);
        removeMcpButton.setDisable(busy);
        rescanButton.setDisable(busy);
        for (int index = 0; index < pluginButtons.size(); index++) {
            pluginButtons.get(index).setDisable(busy);
        }
    }

    private boolean submit(Runnable task) {
        try {
            state.getExecutor().submit(task);
            return true;
        } catch (RejectedExecutionException error) {
            Ui.setStatusError(status, "Too many pending tasks; try again shortly.");
            return false;
        }
    }

    private McpServerConfig showMcpDialog() {
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        ThemeManager.install(dialog, state);
        dialog.setTitle("Add MCP server");
        dialog.setHeaderText("Configuration is not verification; use Test after saving.");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        TextField idField = new TextField();
        TextField nameField = new TextField();
        ComboBox<String> transportBox = new ComboBox<String>(
            FXCollections.observableArrayList("stdio", "http", "sse"));
        TextField commandField = new TextField();
        TextField argumentsField = new TextField();
        TextField endpointField = new TextField();
        TextField tokenField = new TextField();
        CheckBox trustBox = new CheckBox("I trust this server and allow its tools to run");
        idField.setPromptText("Unique id, e.g. local-tools");
        nameField.setPromptText("Display name");
        transportBox.getSelectionModel().select(0);
        commandField.setPromptText("Command for stdio");
        argumentsField.setPromptText("Arguments for stdio, separated by spaces");
        endpointField.setPromptText("Endpoint for http or sse");
        tokenField.setPromptText("Credential reference (optional, never a secret)");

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
        form.add(new Label("Id"), 0, row);
        form.add(idField, 1, row);
        row++;
        form.add(new Label("Name"), 0, row);
        form.add(nameField, 1, row);
        row++;
        form.add(new Label("Transport"), 0, row);
        form.add(transportBox, 1, row);
        row++;
        form.add(new Label("Command"), 0, row);
        form.add(commandField, 1, row);
        row++;
        form.add(new Label("Arguments"), 0, row);
        form.add(argumentsField, 1, row);
        row++;
        form.add(new Label("Endpoint"), 0, row);
        form.add(endpointField, 1, row);
        row++;
        form.add(new Label("Token reference"), 0, row);
        form.add(tokenField, 1, row);
        row++;
        form.add(trustBox, 1, row);
        dialog.getDialogPane().setContent(form);

        ButtonType result = dialog.showAndWait().orElse(ButtonType.CANCEL);
        if (result != ButtonType.OK) {
            return null;
        }
        McpServerConfig config = new McpServerConfig();
        config.setId(idField.getText());
        config.setName(nameField.getText());
        config.setTransport(transportBox.getSelectionModel().getSelectedItem());
        config.setCommand(commandField.getText());
        config.setArguments(argumentsField.getText());
        config.setEndpoint(endpointField.getText());
        config.setTokenReference(tokenField.getText());
        config.setTrusted(trustBox.isSelected());
        return config;
    }

    private void renderPlugins() {
        List<PluginDescriptor> descriptors = state.getPlugins().getDescriptors();
        ArrayList<Node> rows = new ArrayList<Node>();
        pluginButtons.clear();
        if (descriptors.isEmpty()) {
            rows.add(new EmptyState("plugin", "No plugins discovered",
                "Place a signed plugin manifest in the plugins directory to register one."));
        } else {
            for (int index = 0; index < descriptors.size(); index++) {
                rows.add(pluginRow(descriptors.get(index)));
            }
        }
        pluginHost.getChildren().setAll(rows);
    }

    private VBox pluginRow(PluginDescriptor descriptor) {
        PluginManifest manifest = descriptor.getManifest();
        Label name = new Label(manifest.getName());
        name.getStyleClass().add("list-title");
        HBox badges = new HBox(6, Ui.chip("v" + manifest.getVersion()),
            Ui.chip("transport: " + manifest.getTransport()),
            Ui.chip(trustStatus(descriptor)));
        String reason = descriptor.getReason();
        String detailText = "Tools available: " + descriptor.getToolNames().size()
            + ". Manifest trust is a claim by the publisher, not a security guarantee.";
        if (reason.length() > 0) {
            detailText = detailText + " " + reason;
        }
        Label detail = Ui.muted(detailText);
        detail.getStyleClass().add("list-subtitle");

        HBox actions = new HBox(8);
        boolean running = state.getPlugins().getProcess(manifest.getId()) != null;
        boolean stdio = "stdio".equals(manifest.getTransport());
        Button start = Ui.button("Start", "subtle-button",
            new PluginStartHandler(manifest.getId()));
        start.setDisable(!stdio || !descriptor.isRunnable() || running);
        Button stop = Ui.button("Stop", "subtle-button",
            new PluginStopHandler(manifest.getId()));
        stop.setDisable(!running);
        pluginButtons.add(start);
        pluginButtons.add(stop);
        actions.getChildren().addAll(start, stop);
        if (!stdio) {
            actions.getChildren().add(Ui.muted("Use Rescan plugins to connect this transport."));
        }

        VBox row = new VBox(6, new HBox(8, name, Ui.spacer(), badges), detail, actions);
        row.getStyleClass().add("list-card");
        return row;
    }

    private String trustStatus(PluginDescriptor descriptor) {
        if (descriptor.getStatus() == PluginDescriptor.Status.UNTRUSTED) {
            return "Untrusted";
        }
        if (descriptor.getStatus() == PluginDescriptor.Status.INTEGRITY_FAILED) {
            return "Integrity failed";
        }
        if (descriptor.getStatus() == PluginDescriptor.Status.START_FAILED) {
            return "Start failed";
        }
        return descriptor.getManifest().isTrusted() ? "Trusted" : "Not trusted";
    }

    private VBox trustContent() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted(
            "MCP servers are local child processes (stdio) or HTTP/SSE endpoints reached "
            + "over JSON-RPC; treat every configured server as trusted code."));
        box.getChildren().add(Ui.muted(
            "Plugins are verified against their manifest hash; tools come from declared "
            + "capabilities plus tools/list discovered after a successful handshake."));
        box.getChildren().add(Ui.muted(
            "Discovery never exposes tools from untrusted or integrity-failed plugins."));
        box.getChildren().add(Ui.muted(
            "Codex App Server is experimental and pinned to a specific interface version."));
        box.getChildren().add(Ui.muted(
            "A configured adapter is not a verified live integration; configuration "
            + "and availability are separate facts."));
        return box;
    }

    private class AddMcpHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            McpServerConfig config = showMcpDialog();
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
            setBusy(true);
            Ui.setStatus(status, "Removing MCP server configuration...");
            if (!submit(new RemoveMcpTask(config.getId()))) {
                setBusy(false);
            }
        }
    }

    private class RescanHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            setBusy(true);
            Ui.setStatus(status, "Reloading plugin manifests in the background...");
            if (!submit(new RescanTask())) {
                setBusy(false);
            }
        }
    }

    private class PluginStartHandler implements EventHandler<ActionEvent> {

        private final String id;

        PluginStartHandler(String value) {
            this.id = value;
        }

        public void handle(ActionEvent event) {
            setBusy(true);
            Ui.setStatus(status, "Starting plugin in the background...");
            if (!submit(new PluginStartTask(this.id))) {
                setBusy(false);
            }
        }
    }

    private class PluginStopHandler implements EventHandler<ActionEvent> {

        private final String id;

        PluginStopHandler(String value) {
            this.id = value;
        }

        public void handle(ActionEvent event) {
            setBusy(true);
            Ui.setStatus(status, "Stopping plugin in the background...");
            if (!submit(new PluginStopTask(this.id))) {
                setBusy(false);
            }
        }
    }

    private class LoadMcpTask implements Runnable {

        public void run() {
            try {
                Platform.runLater(new LoadMcpPosted(mcp.configs(), null));
            } catch (Exception error) {
                Platform.runLater(new LoadMcpPosted(null, error.getMessage()));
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
            if (this.error != null) {
                Ui.setStatusError(status, "Could not load MCP servers: " + this.error);
                return;
            }
            applyMcpConfigs(this.configs);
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
                Platform.runLater(new McpActionPosted(null, error.getMessage()));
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
                Platform.runLater(new McpActionPosted(null, error.getMessage()));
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
                Platform.runLater(new McpActionPosted(null, error.getMessage()));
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
            setBusy(false);
            if (this.error != null) {
                Ui.setStatusError(status, "MCP action failed: " + this.error);
                return;
            }
            Ui.setStatusSuccess(status, this.message);
            submit(new LoadMcpTask());
        }
    }

    private class RescanTask implements Runnable {

        public void run() {
            try {
                state.getPlugins().refresh(state.getTools());
                Platform.runLater(new PluginActionPosted(
                    "Plugin manifests and tools were refreshed.", null));
            } catch (Exception error) {
                Platform.runLater(new PluginActionPosted(null, error.getMessage()));
            }
        }
    }

    private class PluginStartTask implements Runnable {

        private final String id;

        PluginStartTask(String value) {
            this.id = value;
        }

        public void run() {
            try {
                state.getPlugins().start(this.id);
                state.getPlugins().registerTools(state.getTools());
                Platform.runLater(new PluginActionPosted("Plugin started; tools registered.", null));
            } catch (Exception error) {
                Platform.runLater(new PluginActionPosted(null, error.getMessage()));
            }
        }
    }

    private class PluginStopTask implements Runnable {

        private final String id;

        PluginStopTask(String value) {
            this.id = value;
        }

        public void run() {
            state.getPlugins().stop(this.id);
            Platform.runLater(new PluginActionPosted("Plugin stopped.", null));
        }
    }

    private class PluginActionPosted implements Runnable {

        private final String message;
        private final String error;

        PluginActionPosted(String messageValue, String errorValue) {
            this.message = messageValue;
            this.error = errorValue;
        }

        public void run() {
            setBusy(false);
            renderPlugins();
            if (this.error != null) {
                Ui.setStatusError(status, "Plugin action failed: " + this.error);
            } else {
                Ui.setStatusSuccess(status, this.message);
            }
        }
    }
}
