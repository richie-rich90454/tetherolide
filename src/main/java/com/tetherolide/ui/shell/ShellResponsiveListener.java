package com.tetherolide.ui.shell;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.layout.HBox;

/** Marks the header compact once the window is too narrow for the full layout. */
final class ShellResponsiveListener implements ChangeListener<Number> {

    private static final double COMPACT_WIDTH = 820;

    private final HBox headerBar;

    ShellResponsiveListener(HBox headerBarValue) {
        this.headerBar = headerBarValue;
    }

    public void changed(ObservableValue<? extends Number> source, Number oldValue,
                        Number newValue) {
        boolean compact = newValue.doubleValue() < COMPACT_WIDTH;
        if (compact && !headerBar.getStyleClass().contains("compact")) {
            headerBar.getStyleClass().add("compact");
        } else if (!compact) {
            headerBar.getStyleClass().remove("compact");
        }
    }
}
