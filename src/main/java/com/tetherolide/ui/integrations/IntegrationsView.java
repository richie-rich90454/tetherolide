package com.tetherolide.ui.integrations;

import com.tetherolide.app.AppState;
import com.tetherolide.harness.CodexHarnessAdapter;
import com.tetherolide.harness.HarnessDescriptor;
import com.tetherolide.mcp.McpManager;
import com.tetherolide.mcp.McpPromptInfo;
import com.tetherolide.mcp.McpResourceInfo;
import com.tetherolide.mcp.McpResourceTemplateInfo;
import com.tetherolide.mcp.McpServerConfig;
import com.tetherolide.mcp.McpServerStatus;
import com.tetherolide.mcp.McpToolInfo;
import com.tetherolide.plugin.PluginDescriptor;
import com.tetherolide.plugin.PluginManifest;
import com.tetherolide.plugin.PluginTrustStatus;
import com.tetherolide.plugin.PluginTrustStore;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.PageHeader;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Alert;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.io.IOException;

/** Status and controls for optional harnesses, MCP servers and plugins. */
public final class IntegrationsView {

    private static final double COMPACT_WIDTH = 900;

    private final AppState state;
    private final McpManager mcp;
    private final ObservableList<String> mcpNames = FXCollections.observableArrayList();
    private final ListView<String> mcpList = new ListView<String>(mcpNames);
    private final ArrayList<McpServerConfig> mcpConfigs = new ArrayList<McpServerConfig>();
    private final ArrayList<McpServerStatus> mcpStatuses = new ArrayList<McpServerStatus>();
    private final VBox mcpDetail = new VBox(6);
    private final VBox pluginHost = new VBox(8);
    private final ArrayList<Button> pluginButtons = new ArrayList<Button>();
    private final Label status = Ui.status("");
    private final Button addMcpButton = Ui.button("Add MCP server", "primary-button",
        new AddMcpHandler());
    private final Button testMcpButton = Ui.button("Test", "subtle-button", new TestMcpHandler());
    private final Button removeMcpButton = Ui.button("Remove", "danger-button",
        new RemoveMcpHandler());
    private final Button reconnectMcpButton = Ui.button("Reconnect", "subtle-button",
        new ReconnectMcpHandler());
    private final Button readResourceButton = Ui.button("Read resource", "subtle-button",
        new ReadResourceHandler());
    private final Button runPromptButton = Ui.button("Run prompt", "subtle-button",
        new RunPromptHandler());
    private final Button refreshServersButton = Ui.button("Refresh servers", "subtle-button",
        new RefreshServersHandler());
    private final Button rescanButton = Ui.button("Rescan plugins", "subtle-button",
        new RescanHandler());
    private final Button trustedKeysButton = Ui.button("Trusted keys...", "subtle-button",
        new TrustedKeysHandler());
    private StackRow toolsWorkspace;
    private StackRow mcpActions;
    private StackRow mcpDetails;
    private boolean loadingFirst;

    public IntegrationsView(AppState stateValue) {
        this.state = stateValue;
        this.mcp = state.getMcp();
        mcpList.setPrefHeight(160);
        mcpList.setAccessibleText("Configured MCP servers");
        mcpList.getSelectionModel().selectedItemProperty().addListener(new McpSelectionHandler());
        status.getStyleClass().add("footer-hint");
        status.setAccessibleRole(AccessibleRole.TEXT);
        renderPlugins();
        loadingFirst = true;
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
        VBox pluginControls = new VBox(8, new HBox(8, rescanButton, trustedKeysButton),
            pluginHost);
        servicesColumn.getChildren().add(new SectionCard("Plugins",
            "Review discovered plugin manifests and control eligible processes.", pluginControls));

        HBox.setHgrow(executionColumn, Priority.ALWAYS);
        HBox.setHgrow(servicesColumn, Priority.ALWAYS);
        toolsWorkspace = new StackRow(16, executionColumn, servicesColumn);
        inner.getChildren().add(toolsWorkspace.node());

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
        scroll.widthProperty().addListener(new WidthListener());
        applyWidth(scroll.getWidth());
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
        mcpActions = new StackRow(8, addMcpButton, testMcpButton, removeMcpButton);
        mcpDetails = new StackRow(8, reconnectMcpButton, readResourceButton,
            runPromptButton, refreshServersButton);
        mcpDetail.getChildren().setAll(Ui.muted(loadingFirst
            ? "Loading MCP servers..."
            : "Select a server to see what its last handshake reported."));
        return new VBox(8, mcpList, mcpActions.node(), mcpDetails.node(), mcpDetail);
    }

    private void applyStatuses(List<McpServerStatus> statuses) {
        mcpStatuses.clear();
        if (statuses != null) {
            mcpStatuses.addAll(statuses);
        }
        renderMcpDetail();
    }

    private McpServerStatus selectedStatus() {
        McpServerConfig config = selectedMcp();
        if (config == null) {
            return null;
        }
        for (int index = 0; index < mcpStatuses.size(); index++) {
            if (config.getId().equals(mcpStatuses.get(index).getId())) {
                return mcpStatuses.get(index);
            }
        }
        return null;
    }

    private void renderMcpDetail() {
        mcpDetail.getChildren().clear();
        McpServerConfig config = selectedMcp();
        if (config == null) {
            mcpDetail.getChildren().add(Ui.muted(
                "Select a server to see what its last handshake reported."));
            return;
        }
        McpServerStatus current = selectedStatus();
        Label title = new Label(config.getId() + " (" + config.getTransport() + ")");
        title.getStyleClass().add("list-title");
        mcpDetail.getChildren().add(title);
        if (current == null) {
            mcpDetail.getChildren().add(Ui.muted(
                "Configured only. No live connection has been attempted in this session."));
            return;
        }
        if (current.isConnected()) {
            mcpDetail.getChildren().add(Ui.muted("Verified: connected (protocol "
                + emptyAs(current.getNegotiatedVersion(), "not reported") + ")."));
        } else if (current.getLastError().length() > 0) {
            mcpDetail.getChildren().add(Ui.muted(
                "Not connected: " + truncate(current.getLastError(), 300)));
        } else {
            mcpDetail.getChildren().add(Ui.muted("Not connected."));
        }
        mcpDetail.getChildren().add(Ui.muted("Tools (" + current.getTools().size() + "): "
            + toolNames(current.getTools())));
        mcpDetail.getChildren().add(Ui.muted("Resources (" + current.getResources().size()
            + "): " + resourceNames(current.getResources())));
        mcpDetail.getChildren().add(Ui.muted("Resource templates ("
            + current.getResourceTemplates().size() + "): "
            + templateNames(current.getResourceTemplates())));
        mcpDetail.getChildren().add(Ui.muted("Prompts (" + current.getPrompts().size()
            + "): " + promptNames(current.getPrompts())));
        if (current.getLastNotification().length() > 0) {
            mcpDetail.getChildren().add(Ui.muted("Last server notification: "
                + truncate(current.getLastNotification(), 300)));
        }
        mcpDetail.getChildren().add(Ui.muted(
            "Status reflects the last handshake; availability can change and is not a guarantee."));
    }

    private static String toolNames(List<McpToolInfo> tools) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < tools.size() && index < 20; index++) {
            if (index > 0) {
                builder.append(", ");
            }
            builder.append(tools.get(index).getName());
        }
        if (tools.size() > 20) {
            builder.append(", ...");
        }
        return builder.length() == 0 ? "none" : builder.toString();
    }

    private static String resourceNames(List<McpResourceInfo> resources) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < resources.size() && index < 20; index++) {
            if (index > 0) {
                builder.append(", ");
            }
            builder.append(resources.get(index).getUri());
        }
        if (resources.size() > 20) {
            builder.append(", ...");
        }
        return builder.length() == 0 ? "none" : builder.toString();
    }

    private static String templateNames(List<McpResourceTemplateInfo> templates) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < templates.size() && index < 20; index++) {
            if (index > 0) {
                builder.append(", ");
            }
            builder.append(templates.get(index).getUriTemplate());
        }
        if (templates.size() > 20) {
            builder.append(", ...");
        }
        return builder.length() == 0 ? "none" : builder.toString();
    }

    private static String promptNames(List<McpPromptInfo> prompts) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < prompts.size() && index < 20; index++) {
            if (index > 0) {
                builder.append(", ");
            }
            builder.append(prompts.get(index).getName());
        }
        if (prompts.size() > 20) {
            builder.append(", ...");
        }
        return builder.length() == 0 ? "none" : builder.toString();
    }

    private static String emptyAs(String value, String fallback) {
        return value == null || value.length() == 0 ? fallback : value;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "...";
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
        reconnectMcpButton.setDisable(busy);
        readResourceButton.setDisable(busy);
        runPromptButton.setDisable(busy);
        refreshServersButton.setDisable(busy);
        rescanButton.setDisable(busy);
        trustedKeysButton.setDisable(busy);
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
        McpDialogFields fields = new McpDialogFields();
        dialog.getDialogPane().setContent(mcpForm(fields));
        dialog.getDialogPane().lookupButton(ButtonType.OK).addEventFilter(
            ActionEvent.ACTION, new McpDialogOkHandler(fields.idField, fields.transportBox,
                fields.commandField, fields.endpointField, fields.trustBox, fields.errorLabel));
        ButtonType result = dialog.showAndWait().orElse(ButtonType.CANCEL);
        if (result != ButtonType.OK) {
            return null;
        }
        return fields.toConfig();
    }

    private GridPane mcpForm(McpDialogFields fields) {
        GridPane form = new GridPane();
        form.setHgap(12);
        form.setVgap(8);
        ColumnConstraints labels = new ColumnConstraints();
        labels.setHgrow(Priority.NEVER);
        ColumnConstraints fieldsColumn = new ColumnConstraints();
        fieldsColumn.setHgrow(Priority.ALWAYS);
        form.getColumnConstraints().add(labels);
        form.getColumnConstraints().add(fieldsColumn);
        int row = addFormRow(form, 0, "Id", fields.idField);
        row = addFormRow(form, row, "Name", fields.nameField);
        row = addFormRow(form, row, "Transport", fields.transportBox);
        row = addFormRow(form, row, "Command", fields.commandField);
        row = addFormRow(form, row, "Arguments", fields.argumentsField);
        row = addFormRow(form, row, "Endpoint", fields.endpointField);
        row = addFormRow(form, row, "Token reference", fields.tokenField);
        form.add(fields.trustBox, 1, row);
        row++;
        form.add(fields.errorLabel, 1, row);
        return form;
    }

    private int addFormRow(GridPane form, int row, String label, Node control) {
        form.add(fieldLabel(label, control), 0, row);
        form.add(control, 1, row);
        return row + 1;
    }

    private static final class McpDialogFields {

        final TextField idField = new TextField();
        final TextField nameField = new TextField();
        final ComboBox<String> transportBox = new ComboBox<String>(
            FXCollections.observableArrayList("stdio", "http", "sse"));
        final TextField commandField = new TextField();
        final TextField argumentsField = new TextField();
        final TextField endpointField = new TextField();
        final TextField tokenField = new TextField();
        final CheckBox trustBox = new CheckBox("I trust this server and allow its tools to run");
        final Label errorLabel = Ui.status("");

        McpDialogFields() {
            errorLabel.getStyleClass().add("status-error");
            idField.setPromptText("Unique id, e.g. local-tools");
            nameField.setPromptText("Display name");
            transportBox.getSelectionModel().select(0);
            commandField.setPromptText("Command for stdio");
            argumentsField.setPromptText("Arguments for stdio, separated by spaces");
            endpointField.setPromptText("Endpoint for http or sse");
            tokenField.setPromptText("Credential reference (optional, never a secret)");
            idField.setAccessibleText("Server id");
            nameField.setAccessibleText("Server display name");
            transportBox.setAccessibleText("Server transport");
            commandField.setAccessibleText("Command for stdio transport");
            argumentsField.setAccessibleText("Arguments for stdio transport");
            endpointField.setAccessibleText("Endpoint for http or sse transport");
            tokenField.setAccessibleText("Credential reference");
        }

        McpServerConfig toConfig() {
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
    }

    private Label fieldLabel(String text, Node control) {
        Label label = new Label(text);
        label.setLabelFor(control);
        return label;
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
            return null;
        }
        if (arguments.length() > 8192) {
            return "Prompt arguments are too large.";
        }
        if (arguments.charAt(0) != '{'
                || arguments.charAt(arguments.length() - 1) != '}') {
            return "Prompt arguments must be a JSON object.";
        }
        return null;
    }

    private class McpDialogOkHandler implements EventHandler<ActionEvent> {

        private final TextField idField;
        private final ComboBox<String> transportBox;
        private final TextField commandField;
        private final TextField endpointField;
        private final CheckBox trustBox;
        private final Label errorLabel;

        McpDialogOkHandler(TextField idValue, ComboBox<String> transportValue,
                            TextField commandValue, TextField endpointValue,
                            CheckBox trustValue, Label errorValue) {
            this.idField = idValue;
            this.transportBox = transportValue;
            this.commandField = commandValue;
            this.endpointField = endpointValue;
            this.trustBox = trustValue;
            this.errorLabel = errorValue;
        }

        public void handle(ActionEvent event) {
            String problem = mcpConfigProblem(this.idField.getText(),
                this.transportBox.getSelectionModel().getSelectedItem(),
                this.commandField.getText(), this.endpointField.getText(),
                this.trustBox.isSelected());
            if (problem != null) {
                Ui.setStatusError(this.errorLabel, problem);
                event.consume();
            }
        }
    }

    private String showReadResourceDialog() {
        McpServerStatus current = selectedStatus();
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        ThemeManager.install(dialog, state);
        dialog.setTitle("Read resource");
        dialog.setHeaderText("The server returns the content; nothing is edited here.");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        ComboBox<String> uriBox = new ComboBox<String>();
        uriBox.setEditable(true);
        if (current != null) {
            for (int index = 0; index < current.getResources().size(); index++) {
                uriBox.getItems().add(current.getResources().get(index).getUri());
            }
            if (!uriBox.getItems().isEmpty()) {
                uriBox.getSelectionModel().select(0);
            }
        }
        uriBox.setPromptText("Resource URI");
        uriBox.setAccessibleText("Resource URI");
        Label errorLabel = Ui.status("");
        errorLabel.getStyleClass().add("status-error");
        VBox content = new VBox(8, fieldLabel("Resource URI", uriBox), uriBox, errorLabel);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().lookupButton(ButtonType.OK).addEventFilter(
            ActionEvent.ACTION, new ResourceUriOkHandler(uriBox, errorLabel));
        ButtonType result = dialog.showAndWait().orElse(ButtonType.CANCEL);
        if (result != ButtonType.OK) {
            return null;
        }
        String uri = uriBox.getEditor().getText();
        return uri == null ? "" : uri.trim();
    }

    private PromptInput showPromptDialog() {
        McpServerStatus current = selectedStatus();
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        ThemeManager.install(dialog, state);
        dialog.setTitle("Run prompt");
        dialog.setHeaderText("Arguments are sent as a JSON object.");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        ComboBox<String> promptBox = new ComboBox<String>();
        promptBox.setEditable(true);
        if (current != null) {
            for (int index = 0; index < current.getPrompts().size(); index++) {
                promptBox.getItems().add(current.getPrompts().get(index).getName());
            }
            if (!promptBox.getItems().isEmpty()) {
                promptBox.getSelectionModel().select(0);
            }
        }
        promptBox.setPromptText("Prompt name");
        promptBox.setAccessibleText("Prompt name");
        TextArea argumentsArea = new TextArea("{}");
        argumentsArea.setAccessibleText("Prompt arguments as a JSON object");
        argumentsArea.setPrefRowCount(4);
        argumentsArea.setWrapText(true);
        Label errorLabel = Ui.status("");
        errorLabel.getStyleClass().add("status-error");
        VBox content = new VBox(8, fieldLabel("Prompt", promptBox), promptBox,
            fieldLabel("Arguments (JSON object)", argumentsArea), argumentsArea, errorLabel);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().lookupButton(ButtonType.OK).addEventFilter(
            ActionEvent.ACTION, new PromptOkHandler(promptBox, argumentsArea, errorLabel));
        ButtonType result = dialog.showAndWait().orElse(ButtonType.CANCEL);
        if (result != ButtonType.OK) {
            return null;
        }
        String name = promptBox.getEditor().getText();
        return new PromptInput(name == null ? "" : name.trim(), argumentsArea.getText());
    }

    private void showResultDialog(String title, String content) {
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        ThemeManager.install(dialog, state);
        dialog.setTitle(title);
        TextArea area = new TextArea(truncate(content, 20000));
        area.setAccessibleText(title + " content");
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(14);
        area.setPrefColumnCount(60);
        dialog.getDialogPane().setContent(area);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.showAndWait();
    }

    private static final class PromptInput {

        private final String name;
        private final String arguments;

        PromptInput(String nameValue, String argumentsValue) {
            this.name = nameValue;
            this.arguments = argumentsValue;
        }
    }

    private class ResourceUriOkHandler implements EventHandler<ActionEvent> {

        private final ComboBox<String> uriBox;
        private final Label errorLabel;

        ResourceUriOkHandler(ComboBox<String> uriValue, Label errorValue) {
            this.uriBox = uriValue;
            this.errorLabel = errorValue;
        }

        public void handle(ActionEvent event) {
            String problem = resourceUriProblem(this.uriBox.getEditor().getText());
            if (problem != null) {
                Ui.setStatusError(this.errorLabel, problem);
                event.consume();
            }
        }
    }

    private class PromptOkHandler implements EventHandler<ActionEvent> {

        private final ComboBox<String> promptBox;
        private final TextArea argumentsArea;
        private final Label errorLabel;

        PromptOkHandler(ComboBox<String> promptValue, TextArea argumentsValue,
                Label errorValue) {
            this.promptBox = promptValue;
            this.argumentsArea = argumentsValue;
            this.errorLabel = errorValue;
        }

        public void handle(ActionEvent event) {
            String problem = promptProblem(this.promptBox.getEditor().getText(),
                this.argumentsArea.getText());
            if (problem != null) {
                Ui.setStatusError(this.errorLabel, problem);
                event.consume();
            }
        }
    }

    /**
     * True when the page is narrow enough that fixed rows must stack vertically.
     * Package-private so it can be tested without starting JavaFX.
     */
    static boolean stacked(double width) {
        return width > 0 && width < COMPACT_WIDTH;
    }

    private void applyWidth(double width) {
        if (toolsWorkspace != null) {
            toolsWorkspace.apply(width);
        }
        if (mcpActions != null) {
            mcpActions.apply(width);
        }
        if (mcpDetails != null) {
            mcpDetails.apply(width);
        }
    }

    private class WidthListener implements ChangeListener<Number> {

        public void changed(ObservableValue<? extends Number> observable,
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

    private class McpSelectionHandler implements ChangeListener<String> {

        public void changed(ObservableValue<? extends String> observable,
                String oldValue, String newValue) {
            renderMcpDetail();
        }
    }

    private void renderPlugins() {
        List<PluginDescriptor> descriptors = state.getPlugins().getDescriptors();
        ArrayList<Node> rows = new ArrayList<Node>();
        pluginButtons.clear();
        if (descriptors.isEmpty()) {
            rows.add(new EmptyState("integrations", "No plugins discovered",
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
            + ". Signed manifests are verified against trusted publisher keys.";
        if (descriptor.getTrustWarning().length() > 0) {
            detailText = detailText + " WARNING: " + descriptor.getTrustWarning();
        }
        if (reason.length() > 0) {
            detailText = detailText + " " + reason;
        }
        Label detail = Ui.muted(detailText);
        detail.getStyleClass().add("list-subtitle");

        HBox actions = new HBox(8);
        boolean running = state.getPlugins().isRunning(manifest.getId());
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
            actions.getChildren().add(Ui.muted(
                "Rescan plugins reloads manifests and tools; it does not start this transport."));
        }

        VBox row = new VBox(6, new HBox(8, name, Ui.spacer(), badges), detail, actions);
        row.getStyleClass().add("list-card");
        return row;
    }

    private String trustStatus(PluginDescriptor descriptor) {
        PluginTrustStatus trust = descriptor.getTrustStatus();
        if (trust == PluginTrustStatus.SIGNED_TRUSTED) {
            return "Signed: trusted key";
        }
        if (trust == PluginTrustStatus.SIGNED_UNKNOWN_KEY) {
            return "Signed: unknown key";
        }
        if (trust == PluginTrustStatus.INVALID_SIGNATURE) {
            return "Invalid signature";
        }
        if (state.getPlugins().isAllowUnsigned()) {
            return "Unsigned (allowed by setting)";
        }
        return "Unsigned";
    }

    private VBox trustContent() {
        VBox box = new VBox(8);
        box.getChildren().add(Ui.muted(
            "MCP servers are local child processes (stdio) or HTTP/SSE endpoints reached "
            + "over JSON-RPC; treat every configured server as trusted code."));
        box.getChildren().add(Ui.muted(
            "Plugins are trusted only when their Ed25519 manifest signature matches a key "
            + "you imported; the manifest hash is then checked as defense in depth."));
        box.getChildren().add(Ui.muted(
            "Unsigned plugins run only when plugin.allowUnsigned is enabled, and are "
            + "marked with a visible warning."));
        box.getChildren().add(Ui.muted(
            "Discovery never exposes tools from untrusted, unknown-key or invalid-signature plugins."));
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
            String uri = showReadResourceDialog();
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
            PromptInput input = showPromptDialog();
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
            setBusy(true);
            Ui.setStatus(status, "Reloading plugin manifests in the background...");
            if (!submit(new RescanTask())) {
                setBusy(false);
            }
        }
    }

    private class TrustedKeysHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            new TrustedKeysDialog().show();
        }
    }

    /** Lists, imports and removes trusted publisher keys, then rescans on close. */
    private final class TrustedKeysDialog {

        private final Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        private final ObservableList<String> entries = FXCollections.observableArrayList();
        private final ListView<String> keyList = new ListView<String>(entries);
        private final ArrayList<String> keyIds = new ArrayList<String>();
        private final TextArea keyInput = new TextArea();
        private final Label error = Ui.status("");
        private final Button importButton = Ui.button("Import key", "primary-button",
            new ImportKeyHandler());
        private final Button removeKeyButton = Ui.button("Remove key", "danger-button",
            new RemoveKeyHandler());
        private boolean changed;

        TrustedKeysDialog() {
            ThemeManager.install(dialog, state);
            dialog.setTitle("Trusted plugin keys");
            dialog.setHeaderText(
                "A plugin runs only when its signature matches one of these Ed25519 keys.");
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            keyList.setPrefHeight(160);
            keyList.setAccessibleText("Trusted plugin keys");
            keyList.setPlaceholder(new Label("No trusted keys yet."));
            keyInput.setPromptText("Paste a PEM or base64 Ed25519 public key");
            keyInput.setAccessibleText("Ed25519 public key to trust");
            keyInput.setPrefRowCount(4);
            keyInput.setWrapText(true);
            error.getStyleClass().add("status-error");
            VBox content = new VBox(8, keyList, new HBox(8, importButton, removeKeyButton),
                keyInput, error);
            dialog.getDialogPane().setContent(content);
        }

        void show() {
            refresh();
            dialog.showAndWait();
            if (changed) {
                setBusy(true);
                Ui.setStatus(status, "Reloading plugin trust in the background...");
                if (!submit(new RescanTask())) {
                    setBusy(false);
                }
            }
        }

        private void refresh() {
            entries.clear();
            keyIds.clear();
            PluginTrustStore store = state.getPlugins().getTrustStore();
            if (store == null) {
                Ui.setStatusError(error, "No plugin trust store is configured.");
                return;
            }
            List<PluginTrustStore.TrustedKey> keys = store.keys();
            for (int index = 0; index < keys.size(); index++) {
                PluginTrustStore.TrustedKey key = keys.get(index);
                entries.add(key.getKeyId() + " (" + key.getAlgorithm() + ")");
                keyIds.add(key.getKeyId());
            }
        }

        private class ImportKeyHandler implements EventHandler<ActionEvent> {

            public void handle(ActionEvent event) {
                PluginTrustStore store = state.getPlugins().getTrustStore();
                if (store == null) {
                    Ui.setStatusError(error, "No plugin trust store is configured.");
                    return;
                }
                try {
                    PluginTrustStore.TrustedKey key = store.importKey(keyInput.getText());
                    keyInput.clear();
                    changed = true;
                    refresh();
                    Ui.setStatusSuccess(error, "Imported key " + key.getKeyId());
                } catch (IOException failure) {
                    Ui.setStatusError(error, failure.getMessage());
                }
            }
        }

        private class RemoveKeyHandler implements EventHandler<ActionEvent> {

            public void handle(ActionEvent event) {
                PluginTrustStore store = state.getPlugins().getTrustStore();
                int index = keyList.getSelectionModel().getSelectedIndex();
                if (store == null) {
                    Ui.setStatusError(error, "No plugin trust store is configured.");
                    return;
                }
                if (index < 0 || index >= keyIds.size()) {
                    Ui.setStatusError(error, "Select a key to remove first.");
                    return;
                }
                String keyId = keyIds.get(index);
                Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Stop trusting key " + keyId + "?", ButtonType.OK, ButtonType.CANCEL);
                ThemeManager.install(confirm, state);
                confirm.setHeaderText("Plugins signed by this key will stop running.");
                if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
                    return;
                }
                try {
                    store.remove(keyId);
                    changed = true;
                    refresh();
                    Ui.setStatusSuccess(error, "Removed key " + keyId);
                } catch (IOException failure) {
                    Ui.setStatusError(error, failure.getMessage());
                }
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
            boolean first = loadingFirst;
            loadingFirst = false;
            if (this.error != null) {
                setBusy(false);
                mcpDetail.getChildren().setAll(Ui.muted("Could not load MCP servers."));
                Ui.setStatusError(status, "Could not load MCP servers: " + this.error);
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
                Platform.runLater(new StatusPosted(null, error.getMessage(), this.clearBusy));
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
                Ui.setStatusError(status, "Could not load MCP status: " + this.error);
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
                Platform.runLater(new ResourceReadPosted(null, error.getMessage()));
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
            setBusy(false);
            if (this.error != null) {
                Ui.setStatusError(status, "MCP resource read failed: " + this.error);
                return;
            }
            Ui.setStatusSuccess(status, "Resource read completed.");
            showResultDialog("Resource content", this.content);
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
                Platform.runLater(new PromptPosted(null, error.getMessage()));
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
            setBusy(false);
            if (this.error != null) {
                Ui.setStatusError(status, "MCP prompt failed: " + this.error);
                return;
            }
            Ui.setStatusSuccess(status, "Prompt completed.");
            showResultDialog("Prompt result", this.content);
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
                Platform.runLater(new McpActionPosted(null, error.getMessage()));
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
            boolean wasRunning = state.getPlugins().isRunning(this.id);
            state.getPlugins().stop(this.id);
            String message;
            if (wasRunning) {
                message = "Plugin stopped; the tools it registered were unregistered.";
            } else {
                message = "Plugin was not running; no tools were unregistered.";
            }
            Platform.runLater(new PluginActionPosted(message, null));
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
