package com.tetherolide.ui.settings;

import com.tetherolide.ui.components.Ui;
import com.tetherolide.ui.components.UiThreadFactory;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javafx.scene.control.Label;

/** A bounded background executor; the queue keeps repeated saves from piling up. */
final class SettingsTaskQueue {

    private final ThreadPoolExecutor executor;

    SettingsTaskQueue(String name, int capacity) {
        this.executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<Runnable>(capacity),
            new UiThreadFactory(name), new ThreadPoolExecutor.AbortPolicy());
    }

    /** Queues the task, reporting a full queue on the given status label. */
    boolean submit(Runnable task, Label errorStatus) {
        try {
            executor.execute(task);
            return true;
        } catch (RejectedExecutionException error) {
            Ui.setStatusError(errorStatus, "Too many pending tasks; try again shortly.");
            return false;
        }
    }
}
