package com.tetherolide.ui.integrations;

import com.tetherolide.plugin.PluginDescriptor;
import com.tetherolide.plugin.PluginManifest;
import com.tetherolide.ui.components.Ui;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;

/** Start and stop controls for discovered plugins plus their background work. */
final class PluginActionPanel {

    private final IntegrationsView view;

    PluginActionPanel(IntegrationsView viewValue) {
        this.view = viewValue;
    }

    HBox actions(PluginDescriptor descriptor) {
        PluginManifest manifest = descriptor.getManifest();
        HBox actions = new HBox(8);
        boolean running = view.state.getPlugins().isRunning(manifest.getId());
        boolean stdio = "stdio".equals(manifest.getTransport());
        Button start = Ui.button("Start", "subtle-button", new StartHandler(manifest.getId()));
        start.setDisable(view.isBusy() || !stdio || !descriptor.isRunnable() || running);
        Button stop = Ui.button("Stop", "subtle-button", new StopHandler(manifest.getId()));
        stop.setDisable(!running);
        actions.getChildren().addAll(start, stop);
        if (!stdio) {
            actions.getChildren().add(Ui.muted(
                "Rescan plugins reloads manifests and tools; it does not start this transport."));
        }
        return actions;
    }

    private class StartHandler implements EventHandler<ActionEvent> {

        private final String id;

        StartHandler(String value) {
            this.id = value;
        }

        public void handle(ActionEvent event) {
            view.setBusy(true);
            Ui.setStatus(view.status(), "Starting plugin in the background...");
            if (!view.submit(new StartTask(this.id))) {
                view.setBusy(false);
            }
        }
    }

    private class StopHandler implements EventHandler<ActionEvent> {

        private final String id;

        StopHandler(String value) {
            this.id = value;
        }

        public void handle(ActionEvent event) {
            view.setBusy(true);
            Ui.setStatus(view.status(), "Stopping plugin in the background...");
            if (!view.submit(new StopTask(this.id))) {
                view.setBusy(false);
            }
        }
    }

    private class StartTask implements Runnable {

        private final String id;

        StartTask(String value) {
            this.id = value;
        }

        public void run() {
            try {
                view.state.getPlugins().start(this.id);
                view.state.getPlugins().registerTools(view.state.getTools());
                Platform.runLater(new StartedPosted());
            } catch (Exception error) {
                Platform.runLater(new FailurePosted(error));
            }
        }
    }

    private class StopTask implements Runnable {

        private final String id;

        StopTask(String value) {
            this.id = value;
        }

        public void run() {
            boolean wasRunning = view.state.getPlugins().isRunning(this.id);
            try {
                view.state.getPlugins().stop(this.id);
            } catch (Exception error) {
                Platform.runLater(new FailurePosted(error));
                return;
            }
            Platform.runLater(new StoppedPosted(wasRunning));
        }
    }

    private class StartedPosted implements Runnable {

        public void run() {
            view.reportSuccess("Plugin started; tools registered.");
        }
    }

    private class StoppedPosted implements Runnable {

        private final boolean wasRunning;

        StoppedPosted(boolean value) {
            this.wasRunning = value;
        }

        public void run() {
            view.reportSuccess(this.wasRunning
                ? "Plugin stopped; the tools it registered were unregistered."
                : "Plugin was not running; no tools were unregistered.");
        }
    }

    private class FailurePosted implements Runnable {

        private final String message;

        FailurePosted(Exception error) {
            this.message = IntegrationsView.failureText(error);
        }

        public void run() {
            view.reportFailure("Plugin action failed: " + this.message);
        }
    }
}
