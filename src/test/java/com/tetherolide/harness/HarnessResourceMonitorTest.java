package com.tetherolide.harness;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Per-session counters are bounded and an over-budget session is cancelled. */
public class HarnessResourceMonitorTest {

    @Test
    public void countersAreTrackedAndBudgetExceedingIsDetected() {
        HarnessResourceBudget budget = new HarnessResourceBudget();
        budget.setMaxEvents(2);
        budget.setMaxOutputChars(10L);
        budget.setMaxWallClockMillis(60000L);
        budget.setMaxCpuMillis(0L);
        HarnessResourceMonitor monitor = new HarnessResourceMonitor(budget);
        Assertions.assertTrue(monitor.startSession("s-1"));

        monitor.recordEvent("s-1", 6);
        Assertions.assertFalse(monitor.exceedsBudget("s-1"));

        monitor.recordEvent("s-1", 6);
        HarnessResourceUsage usage = monitor.usage("s-1");
        Assertions.assertEquals(2, usage.getEventCount());
        Assertions.assertEquals(12L, usage.getOutputChars());
        Assertions.assertTrue(usage.isEventsExceeded());
        Assertions.assertTrue(usage.isOutputExceeded());
        Assertions.assertTrue(usage.isExceeded());

        monitor.stopSession("s-1");
        Assertions.assertNull(monitor.usage("s-1"));
    }

    @Test
    public void watchdogCancelsAnOverBudgetSession() throws Exception {
        HarnessResourceBudget budget = new HarnessResourceBudget();
        budget.setMaxEvents(1);
        budget.setMaxWallClockMillis(60000L);
        HarnessResourceMonitor monitor = new HarnessResourceMonitor(budget);
        Assertions.assertTrue(monitor.startSession("s-2"));
        RecordingControl control = new RecordingControl();
        monitor.watch("s-2", control);

        monitor.recordEvent("s-2", 1);
        monitor.recordEvent("s-2", 1);

        Assertions.assertTrue(control.await(5000L), "watchdog did not cancel in time");
        Assertions.assertEquals("s-2", control.cancelledSession);
        Assertions.assertNotNull(control.reportedUsage);
        monitor.stopSession("s-2");
    }

    @Test
    public void sessionTableIsBounded() {
        HarnessResourceMonitor monitor = new HarnessResourceMonitor(new HarnessResourceBudget());
        for (int index = 0; index < HarnessResourceMonitor.MAX_SESSIONS; index++) {
            Assertions.assertTrue(monitor.startSession("s-" + index));
        }
        Assertions.assertFalse(monitor.startSession("overflow"));
        monitor.stopAll();
        Assertions.assertTrue(monitor.startSession("fresh"));
        monitor.stopSession("fresh");
    }

    private static final class RecordingControl implements HarnessSessionControl {

        private final CountDownLatch cancelled = new CountDownLatch(1);
        private volatile String cancelledSession = "";
        private volatile HarnessResourceUsage reportedUsage;

        public void cancelSession(String sessionId) {
            this.cancelledSession = sessionId;
            this.cancelled.countDown();
        }

        public void reportBudgetExceeded(String sessionId, HarnessResourceUsage usage) {
            this.reportedUsage = usage;
        }

        boolean await(long millis) throws InterruptedException {
            return this.cancelled.await(millis, TimeUnit.MILLISECONDS);
        }
    }
}
