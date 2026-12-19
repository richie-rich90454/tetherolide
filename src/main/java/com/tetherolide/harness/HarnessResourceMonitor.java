package com.tetherolide.harness;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Tracks bounded resource use per harness session and cancels a session that
 * runs past its budget. All checks are constant-time snapshots; the potentially
 * blocking cancel runs on a daemon watchdog thread, never on the caller's thread.
 */
public final class HarnessResourceMonitor {

    public static final int MAX_SESSIONS = 128;
    public static final long WATCH_INTERVAL_MILLIS = 100L;

    private final HarnessResourceBudget budget;
    private final Map<String, SessionUsage> sessions = new HashMap<String, SessionUsage>();
    private final Map<String, BudgetWatchdog> watchdogs = new HashMap<String, BudgetWatchdog>();

    public HarnessResourceMonitor(HarnessResourceBudget budgetValue) {
        this.budget = budgetValue == null ? new HarnessResourceBudget() : budgetValue;
    }

    public HarnessResourceBudget getBudget() {
        return budget;
    }

    /** Starts tracking a session; false when the session table is full. */
    public boolean startSession(String sessionId) {
        if (sessionId == null || sessionId.length() == 0) {
            return false;
        }
        synchronized (sessions) {
            if (!sessions.containsKey(sessionId) && sessions.size() >= MAX_SESSIONS) {
                return false;
            }
            sessions.put(sessionId, new SessionUsage());
            return true;
        }
    }

    public void stopSession(String sessionId) {
        if (sessionId == null) {
            return;
        }
        BudgetWatchdog watchdog;
        synchronized (watchdogs) {
            watchdog = watchdogs.remove(sessionId);
        }
        if (watchdog != null) {
            watchdog.stop();
        }
        synchronized (sessions) {
            sessions.remove(sessionId);
        }
    }

    public void stopAll() {
        ArrayList<String> ids = new ArrayList<String>();
        synchronized (sessions) {
            Iterator<String> iterator = sessions.keySet().iterator();
            while (iterator.hasNext()) {
                ids.add(iterator.next());
            }
        }
        for (int index = 0; index < ids.size(); index++) {
            stopSession(ids.get(index));
        }
    }

    /** Counts one event and the characters of its raw payload. */
    public void recordEvent(String sessionId, int payloadChars) {
        SessionUsage usage = find(sessionId);
        if (usage == null) {
            return;
        }
        synchronized (usage) {
            usage.eventCount = saturatingAdd(usage.eventCount);
            usage.outputChars = saturatingAdd(usage.outputChars,
                payloadChars < 0 ? 0 : payloadChars);
        }
    }

    public void recordOutput(String sessionId, long chars) {
        SessionUsage usage = find(sessionId);
        if (usage == null) {
            return;
        }
        synchronized (usage) {
            usage.outputChars = saturatingAdd(usage.outputChars, chars < 0 ? 0 : chars);
        }
    }

    /** Records cumulative process CPU time; the largest reported value wins. */
    public void recordCpu(String sessionId, long cpuMillis) {
        SessionUsage usage = find(sessionId);
        if (usage == null) {
            return;
        }
        synchronized (usage) {
            if (cpuMillis > usage.cpuMillis) {
                usage.cpuMillis = cpuMillis;
            }
        }
    }

    /** Snapshot of one session, or null when it is not tracked. */
    public HarnessResourceUsage usage(String sessionId) {
        SessionUsage usage = find(sessionId);
        if (usage == null) {
            return null; // why: no usage is tracked for an unknown session
        }
        long elapsed;
        long cpu;
        long output;
        int events;
        synchronized (usage) {
            elapsed = (System.nanoTime() - usage.startNanos) / 1000000L;
            cpu = usage.cpuMillis;
            output = usage.outputChars;
            events = usage.eventCount;
        }
        return new HarnessResourceUsage(sessionId, elapsed, cpu, output, events,
            overLimit(elapsed, budget.getMaxWallClockMillis()),
            overLimit(cpu, budget.getMaxCpuMillis()),
            overLimit(output, budget.getMaxOutputChars()),
            overLimit(events, budget.getMaxEvents()));
    }

    public boolean exceedsBudget(String sessionId) {
        HarnessResourceUsage snapshot = usage(sessionId);
        return snapshot != null && snapshot.isExceeded();
    }

    /** Starts a daemon watchdog that cancels the session once its budget is exceeded. */
    public void watch(String sessionId, HarnessSessionControl control) {
        if (sessionId == null || control == null) {
            return;
        }
        BudgetWatchdog watchdog = new BudgetWatchdog(sessionId, control);
        synchronized (watchdogs) {
            BudgetWatchdog existing = watchdogs.remove(sessionId);
            if (existing != null) {
                existing.stop();
            }
            watchdogs.put(sessionId, watchdog);
        }
        Thread thread = new Thread(watchdog, "tetherolide-harness-budget");
        thread.setDaemon(true);
        watchdog.setThread(thread);
        thread.start();
    }

    private SessionUsage find(String sessionId) {
        if (sessionId == null) {
            return null; // why: an absent id matches nothing
        }
        synchronized (sessions) {
            return sessions.get(sessionId);
        }
    }

    private static boolean overLimit(long value, long limit) {
        // A budget is exhausted when it is reached, not only after it is passed.
        return limit > 0L && value >= limit;
    }

    private static int saturatingAdd(int current) {
        if (current == Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return current + 1;
    }

    private static long saturatingAdd(long current, long delta) {
        if (delta <= 0L) {
            return current;
        }
        if (current > Long.MAX_VALUE - delta) {
            return Long.MAX_VALUE;
        }
        return current + delta;
    }

    private static final class SessionUsage {

        private final long startNanos = System.nanoTime();
        private long cpuMillis;
        private long outputChars;
        private int eventCount;
    }

    private final class BudgetWatchdog implements Runnable {

        private final String sessionId;
        private final HarnessSessionControl control;
        private volatile boolean running = true;
        private volatile Thread thread;

        BudgetWatchdog(String sessionIdValue, HarnessSessionControl controlValue) {
            this.sessionId = sessionIdValue;
            this.control = controlValue;
        }

        void setThread(Thread value) {
            this.thread = value;
        }

        void stop() {
            running = false;
            Thread current = thread;
            if (current != null) {
                current.interrupt();
            }
        }

        public void run() {
            while (running) {
                try {
                    Thread.sleep(WATCH_INTERVAL_MILLIS);
                } catch (InterruptedException interrupted) {
                    return;
                }
                if (!running) {
                    return;
                }
                HarnessResourceUsage snapshot = usage(sessionId);
                if (snapshot == null) {
                    return;
                }
                if (!snapshot.isExceeded()) {
                    continue;
                }
                running = false;
                try {
                    control.reportBudgetExceeded(sessionId, snapshot);
                } catch (RuntimeException ignored) {
                    // A failing listener must not prevent cancellation.
                }
                try {
                    control.cancelSession(sessionId);
                } catch (Exception ignored) {
                    // Cancellation is best effort; the budget report still went out.
                }
                return;
            }
        }
    }
}
