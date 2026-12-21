package com.tetherolide.ui.providers;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.auth.OAuthConfig;
import com.tetherolide.ui.components.Ui;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;

/**
 * Builds the connect-account form and runs the add-account submission for the
 * Providers view. The view owns the controls; this controller only arranges and
 * submits them.
 */
final class ProviderFormController {

    private final ProvidersView view;

    ProviderFormController(ProvidersView viewValue) {
        this.view = viewValue;
    }

    GridPane form() {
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
        row = addFormRow(form, "Provider", view.providerBox, row);
        row = addFormRow(form, "Display name", view.nameField, row);
        row = addFormRow(form, "Endpoint", view.endpointField, row);
        row = addFormRow(form, "Authentication", view.authTypeBox, row);
        if (oauthSelected()) {
            row = addFormRow(form, "Authorization URL", view.authorizeUrlField, row);
            row = addFormRow(form, "Token URL", view.tokenUrlField, row);
            row = addFormRow(form, "Client ID", view.clientIdField, row);
            if (needsRedirect()) {
                row = addFormRow(form, "Redirect URI", view.redirectUriField, row);
            }
            row = addFormRow(form, "Scopes", view.scopesField, row);
            row = addFormRow(form, "Device URL (optional)", view.deviceUrlField, row);
        } else {
            row = addFormRow(form, "API key", view.keyField, row);
        }
        form.add(view.formError, 0, row, 2, 1);
        row++;
        if (view.compactForm) {
            form.add(view.addButton, 0, row);
        } else {
            form.add(view.addButton, 1, row);
        }
        return form;
    }

    private int addFormRow(GridPane form, String text, Node control, int row) {
        form.add(view.fieldLabel(text, control), 0, row);
        if (view.compactForm) {
            form.add(control, 0, row + 1);
            return row + 2;
        }
        form.add(control, 1, row);
        return row + 1;
    }

    private boolean oauthSelected() {
        String mode = view.authTypeBox.getSelectionModel().getSelectedItem();
        return ProviderRows.isOAuthMode(mode);
    }

    private boolean needsRedirect() {
        String mode = view.authTypeBox.getSelectionModel().getSelectedItem();
        return mode == null || !"device-code".equals(mode);
    }

    /** Rebuilds the form after the auth mode or the compact layout changes. */
    void update() {
        if (view.formHost.getChildren().size() > 0) {
            Node previous = view.formHost.getChildren().get(0);
            if (previous instanceof GridPane) {
                // Detach the reused fields before adopting them into the new grid.
                ((GridPane) previous).getChildren().clear();
            }
        }
        view.formHost.getChildren().setAll(form());
    }

    void add() {
        new AddHandler().handle(null);
    }

    /** Announces an inline error and attaches it to the field that needs fixing. */
    private void showError(String message, Node field) {
        clearFieldHelp();
        view.formError.setText(message);
        view.formError.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
        if (field != null) {
            field.setAccessibleHelp(message);
        }
    }

    private void clearFieldHelp() {
        Node[] fields = formFields();
        for (int index = 0; index < fields.length; index++) {
            fields[index].setAccessibleHelp(null);
        }
    }

    private Node[] formFields() {
        return new Node[] { view.providerBox, view.endpointField, view.authorizeUrlField,
            view.tokenUrlField, view.clientIdField, view.redirectUriField };
    }

    private Node fieldFor(int invalid) {
        switch (invalid) {
            case ProviderRows.FIELD_PROVIDER:
                return view.providerBox;
            case ProviderRows.FIELD_ENDPOINT:
                return view.endpointField;
            case ProviderRows.FIELD_AUTHORIZE_URL:
                return view.authorizeUrlField;
            case ProviderRows.FIELD_TOKEN_URL:
                return view.tokenUrlField;
            case ProviderRows.FIELD_CLIENT_ID:
                return view.clientIdField;
            case ProviderRows.FIELD_REDIRECT_URI:
                return view.redirectUriField;
            default:
                // why: unknown field code; the message is shown without field help.
                return null;
        }
    }

    private class AddHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            String provider = view.providerBox.getSelectionModel().getSelectedItem();
            String mode = view.authTypeBox.getSelectionModel().getSelectedItem();
            int invalid = ProviderRows.firstInvalidField(provider,
                view.endpointField.getText(), mode, view.authorizeUrlField.getText(),
                view.tokenUrlField.getText(), view.clientIdField.getText(),
                view.redirectUriField.getText());
            if (invalid != ProviderRows.FIELD_NONE) {
                showError(ProviderRows.messageFor(invalid), fieldFor(invalid));
                return;
            }
            showError("", null);
            OAuthConfig config = null;
            if (oauthSelected()) {
                config = new OAuthConfig();
                config.setAuthorizeUrl(view.authorizeUrlField.getText());
                config.setTokenUrl(view.tokenUrlField.getText());
                config.setClientId(view.clientIdField.getText());
                config.setRedirectUri(view.redirectUriField.getText());
                config.setScopes(view.scopesField.getText());
                config.setDeviceAuthorizationUrl(view.deviceUrlField.getText());
                config.setUsePkce("oauth-authorization-code-pkce".equals(mode));
            }
            view.addButton.setDisable(true);
            AddRequest request = new AddRequest(provider, view.nameField.getText(),
                view.endpointField.getText(), view.keyField.getText(), mode, config);
            if (!view.submit(new AddTask(request))) {
                view.addButton.setDisable(false);
            }
        }
    }

    /** Immutable capture of one add-account submission. */
    private static final class AddRequest {

        private final String provider;
        private final String name;
        private final String endpoint;
        private final String key;
        private final String mode;
        private final OAuthConfig config;

        AddRequest(String providerValue, String nameValue, String endpointValue,
                   String keyValue, String modeValue, OAuthConfig configValue) {
            this.provider = providerValue;
            this.name = nameValue;
            this.endpoint = endpointValue;
            this.key = keyValue;
            this.mode = modeValue;
            this.config = configValue;
        }

        boolean oauth() {
            return ProviderRows.isOAuthMode(this.mode);
        }
    }

    private class AddTask implements Runnable {

        private final AddRequest request;

        AddTask(AddRequest requestValue) {
            this.request = requestValue;
        }

        public void run() {
            try {
                ProviderAccount account;
                if (this.request.oauth()) {
                    account = view.state.getProviders().addOAuthAccount(this.request.provider,
                        this.request.name, this.request.endpoint, this.request.mode,
                        this.request.config);
                } else {
                    account = view.state.getProviders().addAccount(this.request.provider,
                        this.request.name, this.request.endpoint, this.request.key);
                }
                Platform.runLater(new AddPosted(account, view.loadSnapshot(account.getId()),
                    this.request.mode, null));
            } catch (Exception error) {
                Platform.runLater(new AddPosted(null, null, this.request.mode,
                    error.getMessage()));
            }
        }
    }

    private class AddPosted implements Runnable {

        private final ProviderAccount account;
        private final AccountSnapshot snapshot;
        private final String mode;
        private final String error;

        AddPosted(ProviderAccount accountValue, AccountSnapshot snapshotValue,
                  String modeValue, String errorValue) {
            this.account = accountValue;
            this.snapshot = snapshotValue;
            this.mode = modeValue;
            this.error = errorValue;
        }

        public void run() {
            view.addButton.setDisable(false);
            if (this.error != null) {
                showError("Could not add the account: " + this.error, null);
                return;
            }
            view.applySnapshot(this.snapshot);
            if (ProviderRows.isOAuthMode(this.mode)) {
                view.authorizeUrlField.clear();
                view.tokenUrlField.clear();
                view.clientIdField.clear();
                view.redirectUriField.clear();
                view.scopesField.clear();
                view.deviceUrlField.clear();
            } else {
                view.keyField.clear();
            }
            view.nameField.clear();
            Ui.setStatusSuccess(view.status, "Added " + this.account.getDisplayName() + ".");
        }
    }
}
