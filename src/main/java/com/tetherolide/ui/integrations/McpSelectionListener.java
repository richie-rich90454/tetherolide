package com.tetherolide.ui.integrations;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;

/** Re-renders the detail panel when the selected integration changes. */
final class McpSelectionListener implements ChangeListener<IntegrationEntry> {

    private final IntegrationsView view;

    McpSelectionListener(IntegrationsView viewValue) {
        this.view = viewValue;
    }

    public void changed(ObservableValue<? extends IntegrationEntry> observable,
            IntegrationEntry oldValue, IntegrationEntry newValue) {
        view.renderDetail();
    }
}
