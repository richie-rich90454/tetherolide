package com.tetherolide.ui.integrations;

import com.tetherolide.mcp.McpServerConfig;
import com.tetherolide.mcp.McpServerStatus;
import com.tetherolide.plugin.PluginTrustStore;
import com.tetherolide.ui.components.EmptyState;
import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.theme.ThemeManager;
import java.io.IOException;
import java.util.List;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** MCP server, resource, prompt and trusted-key dialogs for the Integrations view. */
final class McpDialogs {

    private final IntegrationsView view;

    McpDialogs(IntegrationsView viewValue) {
        this.view = viewValue;
    }

    /** Error label with a text role that is re-announced whenever its message changes. */
    private static Label newErrorLabel() {
        Label label = Ui.status("");
        label.getStyleClass().add("status-error");
        label.setAccessibleRole(AccessibleRole.TEXT);
        label.textProperty().addListener(new AnnounceTextChange(label));
        return label;
    }

    private static final class AnnounceTextChange implements ChangeListener<String> {

        private final Label label;

        AnnounceTextChange(Label labelValue) {
            this.label = labelValue;
        }

        public void changed(ObservableValue<? extends String> observable,
                String oldValue, String newValue) {
            this.label.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
        }
    }

    EventHandler<ActionEvent> trustedKeysHandler() {
        return new TrustedKeysHandler();
    }

    McpServerConfig showMcpDialog() {
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        dialog.initOwner(view.ownerWindow());
        ThemeManager.install(dialog, view.state);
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
            // why: the dialog was cancelled.
            return null;
        }
        return fields.toConfig();
    }

    private VBox mcpForm(McpDialogFields fields) {
        VBox stdioFields = new VBox(8,
            fieldRow("Command", fields.commandField),
            fieldRow("Arguments", fields.argumentsField));
        VBox remoteFields = new VBox(8,
            fieldRow("Endpoint", fields.endpointField),
            fieldRow("Token reference", fields.tokenField));
        fields.transportBox.valueProperty().addListener(
            new TransportChanged(stdioFields, remoteFields));
        updateTransport(stdioFields, remoteFields,
            fields.transportBox.getSelectionModel().getSelectedItem());
        return new VBox(8,
            fieldRow("Id", fields.idField),
            fieldRow("Name", fields.nameField),
            fieldRow("Transport", fields.transportBox),
            stdioFields,
            remoteFields,
            fields.trustBox,
            fields.errorLabel);
    }

    private HBox fieldRow(String caption, Node control) {
        Label label = view.fieldLabel(caption, control);
        HBox row = new HBox(8, label, control);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(control, Priority.ALWAYS);
        return row;
    }

    private static void updateTransport(VBox stdioFields, VBox remoteFields,
                                        String transport) {
        boolean remote = "http".equals(transport) || "sse".equals(transport);
        stdioFields.setVisible(!remote);
        stdioFields.setManaged(!remote);
        remoteFields.setVisible(remote);
        remoteFields.setManaged(remote);
    }

    private static final class TransportChanged implements ChangeListener<String> {

        private final VBox stdioFields;
        private final VBox remoteFields;

        TransportChanged(VBox stdioValue, VBox remoteValue) {
            this.stdioFields = stdioValue;
            this.remoteFields = remoteValue;
        }

        public void changed(ObservableValue<? extends String> observable,
                String oldValue, String newValue) {
            updateTransport(stdioFields, remoteFields, newValue);
        }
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
        final Label errorLabel = newErrorLabel();

        McpDialogFields() {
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
            String problem = IntegrationsView.mcpConfigProblem(this.idField.getText(),
                this.transportBox.getSelectionModel().getSelectedItem(),
                this.commandField.getText(), this.endpointField.getText(),
                this.trustBox.isSelected());
            markProblem(problem);
            if (problem != null) {
                Ui.setStatusError(this.errorLabel, problem);
                event.consume();
            }
        }

        /** Points the accessibility help at the field the current problem is about. */
        private void markProblem(String problem) {
            this.idField.setAccessibleHelp(null);
            this.commandField.setAccessibleHelp(null);
            this.endpointField.setAccessibleHelp(null);
            this.trustBox.setAccessibleHelp(null);
            if (problem == null) {
                return;
            }
            if (problem.indexOf("endpoint") >= 0) {
                this.endpointField.setAccessibleHelp(problem);
            } else if (problem.indexOf("command") >= 0) {
                this.commandField.setAccessibleHelp(problem);
            } else if (problem.indexOf("trust") >= 0) {
                this.trustBox.setAccessibleHelp(problem);
            } else {
                this.idField.setAccessibleHelp(problem);
            }
        }
    }

    String showReadResourceDialog() {
        McpServerStatus current = view.selectedStatus();
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        dialog.initOwner(view.ownerWindow());
        ThemeManager.install(dialog, view.state);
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
        Label errorLabel = newErrorLabel();
        VBox content = new VBox(8, view.fieldLabel("Resource URI", uriBox), uriBox, errorLabel);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().lookupButton(ButtonType.OK).addEventFilter(
            ActionEvent.ACTION, new ResourceUriOkHandler(uriBox, errorLabel));
        ButtonType result = dialog.showAndWait().orElse(ButtonType.CANCEL);
        if (result != ButtonType.OK) {
            // why: the dialog was cancelled.
            return null;
        }
        String uri = uriBox.getEditor().getText();
        return uri == null ? "" : uri.trim();
    }

    PromptInput showPromptDialog() {
        McpServerStatus current = view.selectedStatus();
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        dialog.initOwner(view.ownerWindow());
        ThemeManager.install(dialog, view.state);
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
        Label errorLabel = newErrorLabel();
        VBox content = new VBox(8, view.fieldLabel("Prompt", promptBox), promptBox,
            view.fieldLabel("Arguments (JSON object)", argumentsArea), argumentsArea, errorLabel);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().lookupButton(ButtonType.OK).addEventFilter(
            ActionEvent.ACTION, new PromptOkHandler(promptBox, argumentsArea, errorLabel));
        ButtonType result = dialog.showAndWait().orElse(ButtonType.CANCEL);
        if (result != ButtonType.OK) {
            // why: the dialog was cancelled.
            return null;
        }
        String name = promptBox.getEditor().getText();
        return new PromptInput(name == null ? "" : name.trim(), argumentsArea.getText());
    }

    void showResultDialog(String title, String content) {
        Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        dialog.initOwner(view.ownerWindow());
        ThemeManager.install(dialog, view.state);
        dialog.setTitle(title);
        TextArea area = new TextArea(McpDetailRenderer.truncate(content, 20000));
        area.setAccessibleText(title + " content");
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(14);
        area.setPrefColumnCount(60);
        area.getStyleClass().add("monospace");
        dialog.getDialogPane().setContent(area);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.showAndWait();
    }

    static final class PromptInput {

        final String name;
        final String arguments;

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
            String problem = IntegrationsView.resourceUriProblem(this.uriBox.getEditor().getText());
            this.uriBox.setAccessibleHelp(problem);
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
            String problem = IntegrationsView.promptProblem(this.promptBox.getEditor().getText(),
                this.argumentsArea.getText());
            this.promptBox.setAccessibleHelp(null);
            this.argumentsArea.setAccessibleHelp(null);
            if (problem != null) {
                if (problem.indexOf("arguments") >= 0) {
                    this.argumentsArea.setAccessibleHelp(problem);
                } else {
                    this.promptBox.setAccessibleHelp(problem);
                }
                Ui.setStatusError(this.errorLabel, problem);
                event.consume();
            }
        }
    }

    private class TrustedKeysHandler implements EventHandler<ActionEvent> {

        public void handle(ActionEvent event) {
            new TrustedKeysDialog().show();
        }
    }

    /** Lists, imports and removes trusted publisher keys in a table, then rescans on close. */
    private final class TrustedKeysDialog {

        private final Dialog<ButtonType> dialog = new Dialog<ButtonType>();
        private final ObservableList<PluginTrustStore.TrustedKey> entries =
            FXCollections.observableArrayList();
        private final TableView<PluginTrustStore.TrustedKey> keyTable =
            new TableView<PluginTrustStore.TrustedKey>(entries);
        private final TextArea keyInput = new TextArea();
        private final Label error = newErrorLabel();
        private final Label permission = Ui.muted("");
        private final Button importButton = Ui.button("Import key", "primary-button",
            new ImportKeyHandler());
        private final MenuButton manageMenu = new MenuButton("Manage");
        private final MenuItem removeKeyItem = new MenuItem("Remove selected key...");
        private boolean changed;

        TrustedKeysDialog() {
            dialog.initOwner(view.ownerWindow());
            ThemeManager.install(dialog, view.state);            dialog.setTitle("Trusted plugin keys");
            dialog.setHeaderText(
                "A plugin runs only when its signature matches one of these Ed25519 keys.");
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            keyTable.getColumns().add(fingerprintColumn());
            keyTable.getColumns().add(algorithmColumn());
            keyTable.setPrefHeight(200);
            keyTable.setAccessibleText("Trusted plugin keys, with fingerprint and algorithm");
            keyTable.setPlaceholder(new EmptyState("integrations", "No trusted keys yet",
                "Import a publisher key to trust its signed plugins."));
            removeKeyItem.setOnAction(new RemoveKeyHandler());
            manageMenu.getItems().add(removeKeyItem);
            manageMenu.setAccessibleText("Manage trusted keys");
            keyInput.setPromptText("Paste a PEM or base64 Ed25519 public key");
            keyInput.setAccessibleText("Ed25519 public key to trust");
            keyInput.setPrefRowCount(4);
            keyInput.setWrapText(true);
            VBox content = new VBox(8, permission, keyTable,
                new HBox(8, importButton, manageMenu), keyInput, error);
            dialog.getDialogPane().setContent(content);
        }

        private TableColumn<PluginTrustStore.TrustedKey, String> fingerprintColumn() {
            TableColumn<PluginTrustStore.TrustedKey, String> column =
                new TableColumn<PluginTrustStore.TrustedKey, String>(
                    "Key id (SHA-256 fingerprint)");
            column.setCellValueFactory(
                new PropertyValueFactory<PluginTrustStore.TrustedKey, String>("keyId"));
            column.setPrefWidth(360);
            return column;
        }

        private TableColumn<PluginTrustStore.TrustedKey, String> algorithmColumn() {
            TableColumn<PluginTrustStore.TrustedKey, String> column =
                new TableColumn<PluginTrustStore.TrustedKey, String>("Algorithm");
            column.setCellValueFactory(
                new PropertyValueFactory<PluginTrustStore.TrustedKey, String>("algorithm"));
            column.setPrefWidth(100);
            return column;
        }

        void show() {
            refresh();
            dialog.initOwner(view.ownerWindow());
            dialog.showAndWait();
            if (changed) {
                view.rescanPlugins();
            }
        }

        private void refresh() {
            entries.clear();
            PluginTrustStore store = view.state.getPlugins().getTrustStore();
            if (store == null) {
                permission.setText("");
                Ui.setStatusError(error, "No plugin trust store is configured.");
                return;
            }
            List<PluginTrustStore.TrustedKey> keys = store.keys();
            entries.addAll(keys);
            String warning = store.getPermissionWarning();
            permission.setText(warning == null ? "" : warning);
        }

        private class ImportKeyHandler implements EventHandler<ActionEvent> {

            public void handle(ActionEvent event) {
                PluginTrustStore store = view.state.getPlugins().getTrustStore();
                if (store == null) {
                    Ui.setStatusError(error, "No plugin trust store is configured.");
                    return;
                }
                try {
                    PluginTrustStore.TrustedKey key = store.importKey(keyInput.getText());
                    keyInput.clear();
                    keyInput.setAccessibleHelp(null);
                    changed = true;
                    refresh();
                    Ui.setStatusSuccess(error, "Imported key " + key.getKeyId());
                } catch (IOException failure) {
                    keyInput.setAccessibleHelp(failure.getMessage());
                    Ui.setStatusError(error, failure.getMessage());
                }
            }
        }

        private class RemoveKeyHandler implements EventHandler<ActionEvent> {

            public void handle(ActionEvent event) {
                PluginTrustStore store = view.state.getPlugins().getTrustStore();
                PluginTrustStore.TrustedKey selected =
                    keyTable.getSelectionModel().getSelectedItem();
                if (store == null) {
                    Ui.setStatusError(error, "No plugin trust store is configured.");
                    return;
                }
                if (selected == null) {
                    keyTable.setAccessibleHelp("Select a key to remove first.");
                    Ui.setStatusError(error, "Select a key to remove first.");
                    return;
                }
                keyTable.setAccessibleHelp(null);
                Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Stop trusting key " + selected.getKeyId() + "?",
                    ButtonType.OK, ButtonType.CANCEL);
                confirm.initOwner(view.ownerWindow());
                ThemeManager.install(confirm, view.state);
                confirm.setHeaderText("Plugins signed by this key will stop running.");
                if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
                    return;
                }
                try {
                    store.remove(selected.getKeyId());
                    changed = true;
                    refresh();
                    Ui.setStatusSuccess(error, "Removed key " + selected.getKeyId());
                } catch (IOException failure) {
                    Ui.setStatusError(error, failure.getMessage());
                }
            }
        }
    }
}
