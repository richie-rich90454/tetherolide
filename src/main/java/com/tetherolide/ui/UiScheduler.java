package com.tetherolide.ui;

/** Schedules work on the JavaFX thread, or drops it when no toolkit is running. */
public interface UiScheduler {

    void run(Runnable task);

    static UiScheduler platform() {
        return new PlatformUiScheduler();
    }
}
