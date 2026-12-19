package com.tetherolide.ui.integrations;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;

/** Re-renders the MCP detail panel when the selected server changes. */
final class McpSelectionListener implements ChangeListener<String> {

    private final IntegrationsView view;

    McpSelectionListener(IntegrationsView viewValue) {
        this.view = viewValue;
    }

    public void changed(ObservableValue<? extends String> observable,
            String oldValue, String newValue) {
        view.renderMcpDetail();
    }
}
