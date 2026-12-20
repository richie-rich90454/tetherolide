package com.tetherolide.ui;

import java.time.Duration;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The platform scheduler must never block when no toolkit is running. */
public final class UiSchedulerTest {

    @Test
    public void platformSchedulerDropsWorkWithoutAToolkit() {
        CountingTask task = new CountingTask();
        // On Linux Platform.runLater blocks waiting for startup, so this must return quickly.
        Assertions.assertTimeoutPreemptively(Duration.ofSeconds(5),
            new RunScheduler(UiScheduler.platform(), task));
        Assertions.assertEquals(0, task.runs);
    }

    private static final class CountingTask implements Runnable {

        private int runs;

        public void run() {
            runs++;
        }
    }

    private static final class RunScheduler
            implements org.junit.jupiter.api.function.Executable {

        private final UiScheduler scheduler;
        private final Runnable task;

        RunScheduler(UiScheduler schedulerValue, Runnable taskValue) {
            this.scheduler = schedulerValue;
            this.task = taskValue;
        }

        public void execute() {
            this.scheduler.run(this.task);
        }
    }
}
