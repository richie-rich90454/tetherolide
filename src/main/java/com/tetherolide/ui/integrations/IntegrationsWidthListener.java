package com.tetherolide.ui.integrations;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;

/** Re-applies the responsive stacking whenever the Integrations page width changes. */
final class IntegrationsWidthListener implements ChangeListener<Number> {

    private final IntegrationsView view;

    IntegrationsWidthListener(IntegrationsView viewValue) {
        this.view = viewValue;
    }

    public void changed(ObservableValue<? extends Number> observable,
            Number oldValue, Number newValue) {
        apply(newValue.doubleValue());
    }

    void apply(double width) {
        if (view.toolsWorkspace != null) {
            view.toolsWorkspace.apply(width);
        }
        if (view.mcpActions != null) {
            view.mcpActions.apply(width);
        }
        if (view.mcpDetails != null) {
            view.mcpDetails.apply(width);
        }
    }
}
