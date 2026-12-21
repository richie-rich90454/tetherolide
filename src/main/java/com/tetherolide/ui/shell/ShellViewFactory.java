package com.tetherolide.ui.shell;

import com.tetherolide.app.AppState;
import javafx.scene.Parent;
import javafx.scene.control.Label;

/** Builds the workspace views the shell navigates between. */
final class ShellViewFactory {

    private final AppState state;

    ShellViewFactory(AppState stateValue) {
        this.state = stateValue;
    }

    Parent create(String name) {
        if ("Edit".equals(name)) {
            return new com.tetherolide.ui.edit.EditView(state).root();
        }
        if ("Agents".equals(name)) {
            return new com.tetherolide.ui.agents.AgentsView(state).root();
        }
        if ("Models".equals(name)) {
            return new com.tetherolide.ui.models.ModelsView(state).root();
        }
        if ("Library".equals(name)) {
            return new com.tetherolide.ui.library.LibraryView(state).root();
        }
        if ("Providers".equals(name)) {
            return new com.tetherolide.ui.providers.ProvidersView(state).root();
        }
        if ("Integrations".equals(name)) {
            return new com.tetherolide.ui.integrations.IntegrationsView(state).root();
        }
        if ("Data".equals(name)) {
            return new com.tetherolide.ui.data.DataView(state).root();
        }
        if ("Diagnostics".equals(name)) {
            return new com.tetherolide.ui.diagnostics.DiagnosticsView(state).root();
        }
        if ("Settings".equals(name)) {
            return new com.tetherolide.ui.settings.SettingsView(state).root();
        }
        return new Label("Unknown workspace: " + name);
    }
}
