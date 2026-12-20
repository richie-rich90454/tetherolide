package com.tetherolide.ui.library;

import com.tetherolide.ui.components.UiThreadFactory;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Single-threaded background queue shared by the library widgets. */
final class LibraryBackground {

    /** A unit of database or file work that must never run on the FX thread. */
    interface Work {
        void run() throws Exception;
    }

    /** Where a failed background task reports its error, on the FX thread. */
    interface ErrorSink {
        void showError(String message);
    }

    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(4),
        new UiThreadFactory("library"), new ThreadPoolExecutor.AbortPolicy());

    boolean execute(Runnable task) {
        try {
            executor.execute(task);
            return true;
        } catch (RejectedExecutionException error) {
            return false;
        }
    }

    void submit(String activity, Work work, ErrorSink sink) {
        if (!execute(new SubmitTask(activity, work, sink))) {
            sink.showError("Library is busy. Try again in a moment.");
        }
    }

    private static final class SubmitTask implements Runnable {
        private final String activity;
        private final Work work;
        private final ErrorSink sink;

        private SubmitTask(String activity, Work work, ErrorSink sink) {
            this.activity = activity;
            this.work = work;
            this.sink = sink;
        }

        public void run() {
            try {
                work.run();
            } catch (final Exception error) {
                String raw = error.getMessage();
                final String message = raw == null || raw.length() == 0
                    ? error.getClass().getSimpleName() : raw;
                javafx.application.Platform.runLater(new Runnable() {
                    public void run() {
                        sink.showError(activity + " " + message);
                    }
                });
            }
        }
    }
}
