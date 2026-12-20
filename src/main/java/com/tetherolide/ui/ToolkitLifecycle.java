package com.tetherolide.ui;

/**
 * Records whether the JavaFX toolkit has started.
 *
 * <p>The application marks it in {@code start()}; test harnesses that start the
 * toolkit directly mark it after {@code Platform.startup} succeeds.</p>
 */
public final class ToolkitLifecycle {

    private static volatile boolean running;

    private ToolkitLifecycle() {
    }

    public static void markRunning() {
        running = true;
    }

    public static boolean isRunning() {
        return running;
    }
}
