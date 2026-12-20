package com.tetherolide.ui.providers;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.domain.ProviderAccount;
import com.tetherolide.ui.components.Ui;
import java.util.ArrayList;
import java.util.UUID;
import javafx.application.Platform;

/**
 * Background account and model-discovery tasks for the Providers view, plus the
 * FX-thread callbacks that apply their results.
 */
final class ProviderAccountTasks {

    private final ProvidersView view;

    ProviderAccountTasks(ProvidersView viewValue) {
        this.view = viewValue;
    }

    void refresh(UUID focus) {
        view.submit(new RefreshTask(focus));
    }

    boolean delete(UUID id) {
        return view.submit(new DeleteTask(id));
    }

    boolean discover(UUID id) {
        return view.submit(new DiscoverTask(id));
    }

    void loadModels(UUID id) {
        view.submit(new LoadModelsTask(id));
    }

    private class RefreshTask implements Runnable {
        private final UUID focus;

        RefreshTask(UUID focusValue) {
            this.focus = focusValue;
        }

        public void run() {
            try {
                Platform.runLater(new RefreshPosted(view.loadSnapshot(this.focus), null));
            } catch (Exception error) {
                Platform.runLater(new RefreshPosted(null, failureText(error)));
            }
        }
    }

    private class RefreshPosted implements Runnable {
        private final AccountSnapshot snapshot;
        private final String error;

        RefreshPosted(AccountSnapshot snapshotValue, String errorValue) {
            this.snapshot = snapshotValue;
            this.error = errorValue;
        }

        public void run() {
            if (this.error != null) {
                view.setDependentBusy(false);
                view.accountContent.getChildren().setAll(view.accountEmpty);
                Ui.setStatusError(view.status, "Could not refresh accounts: " + this.error);
                return;
            }
            view.applySnapshot(this.snapshot);
        }
    }

    private class DeleteTask implements Runnable {
        private final UUID id;

        DeleteTask(UUID value) {
            this.id = value;
        }

        public void run() {
            try {
                view.state.getProviders().deleteAccount(this.id);
                Platform.runLater(new DeletePosted(view.loadSnapshot(null), null));
            } catch (Exception error) {
                Platform.runLater(new DeletePosted(null, failureText(error)));
            }
        }
    }

    private class DeletePosted implements Runnable {
        private final AccountSnapshot snapshot;
        private final String error;

        DeletePosted(AccountSnapshot snapshotValue, String errorValue) {
            this.snapshot = snapshotValue;
            this.error = errorValue;
        }

        public void run() {
            view.deleteButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(view.status, "Could not delete the account: " + this.error);
                return;
            }
            view.applySnapshot(this.snapshot);
            Ui.setStatusSuccess(view.status, "Account deleted.");
        }
    }

    // Discovery stays off the JavaFX thread.
    private class DiscoverTask implements Runnable {
        private final UUID id;

        DiscoverTask(UUID value) {
            this.id = value;
        }

        public void run() {
            discoverInBackground(this.id);
        }
    }

    void discoverInBackground(UUID id) {
        try {
            int count = view.state.getProviders().discover(id);
            Platform.runLater(new DiscoveryPosted(count, null, id));
        } catch (Exception error) {
            Platform.runLater(new DiscoveryPosted(0, failureText(error), id));
        }
    }

    private class DiscoveryPosted implements Runnable {
        private final int count;
        private final String error;
        private final UUID id;

        DiscoveryPosted(int countValue, String errorValue, UUID idValue) {
            this.count = countValue;
            this.error = errorValue;
            this.id = idValue;
        }

        public void run() {
            view.discoverButton.setDisable(false);
            if (this.error != null) {
                Ui.setStatusError(view.status, "Discovery failed: " + this.error);
                return;
            }
            Ui.setStatusSuccess(view.status, "Discovered " + this.count + " model(s).");
            refresh(this.id);
        }
    }

    private class LoadModelsTask implements Runnable {
        private final UUID id;

        LoadModelsTask(UUID value) {
            this.id = value;
        }

        public void run() {
            try {
                ArrayList<ModelDescriptor> models = new ArrayList<ModelDescriptor>(
                    view.state.getProviders().models(this.id));
                Platform.runLater(new ModelsPosted(this.id, models, null));
            } catch (Exception error) {
                Platform.runLater(new ModelsPosted(this.id,
                    new ArrayList<ModelDescriptor>(), failureText(error)));
            }
        }
    }

    private class ModelsPosted implements Runnable {
        private final UUID id;
        private final ArrayList<ModelDescriptor> models;
        private final String error;

        ModelsPosted(UUID value, ArrayList<ModelDescriptor> values, String errorValue) {
            this.id = value;
            this.models = values;
            this.error = errorValue;
        }

        public void run() {
            if (this.error != null) {
                Ui.setStatusError(view.status, "Could not load models: " + this.error);
                return;
            }
            view.applyModels(this.id, this.models);
        }
    }

    private static String failureText(Exception error) {
        String message = error.getMessage();
        return message == null || message.length() == 0
            ? error.getClass().getSimpleName() : message;
    }
}
