package com.tetherolide.ui;

import javafx.application.Platform;

/** Runs UI work on the FX thread unless no toolkit is running. */
final class PlatformUiScheduler implements UiScheduler {

    public void run(Runnable task) {
        if (!ToolkitLifecycle.isRunning()) {
            // why: Platform.runLater blocks waiting for startup on Linux, so drop it instead.
            return;
        }
        try {
            Platform.runLater(task);
        } catch (IllegalStateException notStarted) {
            // why: the toolkit can stop between the check and the call
        }
    }
}
