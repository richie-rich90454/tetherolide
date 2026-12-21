package com.tetherolide.ui.providers;

import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.provider.ProviderHealth;
import com.tetherolide.ui.components.SectionCard;
import com.tetherolide.ui.components.Ui;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import java.util.UUID;

/**
 * Renders the selected-account detail card and runs the endpoint health check
 * for the Providers view.
 */
final class ProviderDetailController {

    private final ProvidersView view;

    ProviderDetailController(ProvidersView viewValue) {
        this.view = viewValue;
    }

    SectionCard card() {
        view.detailName.getStyleClass().add("section-heading");
        view.detailProvider.getStyleClass().add("label-muted");
        view.detailEndpoint.getStyleClass().add("text-mono");
        view.detailEndpoint.setWrapText(true);
        view.detailAuth.getStyleClass().add("chip");
        view.detailModels.getStyleClass().add("chip");
        HBox heading = new HBox(8, view.detailName, Ui.spacer(), view.detailAuth,
            view.detailModels);
        FlowPane actions = new FlowPane(8, 8, view.healthButton, view.discoverButton,
            view.signInButton, view.deleteButton);
        VBox content = new VBox(8, heading, view.detailProvider, view.detailEndpoint,
            view.detailHealth, view.accountStatus, actions);
        return view.section("Account detail",
            "Endpoint, authentication and actions for the selected account.", content);
    }

    void show(ProviderAccount account) {
        if (account == null) {
            view.detailName.setText("No account selected");
            view.detailProvider.setText("Add or select an account to see its configuration.");
            view.detailEndpoint.setText("");
            view.detailAuth.setText("No account");
            view.detailModels.setText(ProviderRows.modelCountText(-1));
            // why: the heading already says "No account selected"; repeating it here
            // would show the same sentence twice in the same section.
            Ui.setStatus(view.detailHealth, "");
            Ui.setStatus(view.accountStatus, "");
            return;
        }
        view.detailName.setText(account.getDisplayName());
        view.detailProvider.setText(view.providerName(account.getProviderId()));
        String endpoint = account.getEndpoint();
        view.detailEndpoint.setText(endpoint == null || endpoint.length() == 0
            ? "Endpoint: provider default" : endpoint);
        view.detailAuth.setText(ProviderRows.authLabel(account.getAuthType()));
        view.detailModels.setText(ProviderRows.modelCountText(view.modelCount(account.getId())));
        ProviderHealth health = view.state.getProviders().lastHealth(account.getId());
        String healthText = ProviderRows.healthLine(account, health);
        if (ProviderRows.hasProblem(account)) {
            Ui.setStatusError(view.detailHealth, healthText);
        } else if (health != null && health.isHealthy()) {
            Ui.setStatusSuccess(view.detailHealth, healthText);
        } else {
            Ui.setStatus(view.detailHealth, healthText);
        }
        if (account.getAuthErrorKind().length() > 0) {
            Ui.setStatusError(view.accountStatus, "Authentication needs attention: "
                + ProviderRows.errorLabel(account.getAuthErrorKind()));
        } else if (account.getLastErrorKind().length() > 0) {
            Ui.setStatusError(view.accountStatus, "Last request failed: "
                + ProviderRows.errorLabel(account.getLastErrorKind()));
        } else if (account.getLastSuccessAt() > 0) {
            Ui.setStatusSuccess(view.accountStatus,
                "Last success " + ProviderRows.timestamp(account.getLastSuccessAt()));
        } else {
            Ui.setStatus(view.accountStatus, "No requests recorded yet.");
        }
    }

    void checkHealth() {
        new HealthHandler().handle(null);
    }

    private class HealthHandler implements EventHandler<ActionEvent> {
        public void handle(ActionEvent event) {
            UUID id = view.selectedAccountId();
            if (id == null) {
                Ui.setStatus(view.status, "Select an account first.");
                return;
            }
            view.healthButton.setDisable(true);
            Ui.setStatus(view.accountStatus, "Checking the endpoint in the background...");
            if (!view.submit(new HealthTask(id))) {
                view.healthButton.setDisable(false);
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
                health = view.state.getProviders().checkHealth(this.id);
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
            view.healthButton.setDisable(view.selectedAccountId() == null);
            if (this.error != null) {
                Ui.setStatusError(view.accountStatus, "Health check failed: " + this.error);
                return;
            }
            if (this.health.isHealthy()) {
                Ui.setStatusSuccess(view.accountStatus, "Health check passed.");
            } else {
                Ui.setStatusError(view.accountStatus, "Health check reported "
                    + this.health.getState() + ": " + this.health.getMessage());
            }
            view.tasks.refresh(this.id);
        }
    }
}
