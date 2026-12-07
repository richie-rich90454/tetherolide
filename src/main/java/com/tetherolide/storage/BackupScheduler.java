package com.tetherolide.storage;

import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs bounded, non-overlapping automatic backups on a configurable interval.
 * The interval comes from the {@code backup.intervalHours} setting; zero or less
 * means automatic backups are off.
 */
public final class BackupScheduler {

    public static final String INTERVAL_HOURS = "backup.intervalHours";
    public static final String LAST_TIME = "backup.lastTime";
    public static final String LAST_RESULT = "backup.lastResult";
    public static final String LAST_PATH = "backup.lastPath";

    /** One backup attempt; the production job delegates to {@link BackupService}. */
    public interface BackupJob {
        Path run(Path destination);
    }

    private final SettingRepository settings;
    private final Path destination;
    private final BackupJob job;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Object scheduleLock = new Object();
    private final ScheduledExecutorService executor;

    private volatile double intervalHours;
    private volatile long lastTime;
    private volatile String lastResult;
    private volatile String lastPath;
    private volatile boolean closed;
    private ScheduledFuture<?> scheduled;

    public BackupScheduler(BackupService backups, SettingRepository settings, Path destination) {
        this(settings, destination, new ServiceBackupJob(backups));
    }

    public BackupScheduler(SettingRepository settings, Path destination, BackupJob job) {
        this.settings = settings;
        this.destination = destination;
        this.job = job;
        this.executor = Executors.newSingleThreadScheduledExecutor(new BackupThreadFactory());
        this.intervalHours = parseHours(settings.get(INTERVAL_HOURS, "0"));
        this.lastTime = parseLong(settings.get(LAST_TIME, "0"));
        this.lastResult = settings.get(LAST_RESULT, "never");
        this.lastPath = settings.get(LAST_PATH, "");
    }

    /** Schedules the first run when an interval is configured. */
    public void start() {
        synchronized (this.scheduleLock) {
            this.reschedule();
        }
    }

    public double getIntervalHours() {
        return this.intervalHours;
    }

    public long getLastTime() {
        return this.lastTime;
    }

    public String getLastResult() {
        return this.lastResult;
    }

    public String getLastPath() {
        return this.lastPath;
    }

    /** Persists a new interval and reschedules; zero or less turns automatic backups off. */
    public void setIntervalHours(double hours) {
        double safe = hours < 0 ? 0 : hours;
        this.settings.put(INTERVAL_HOURS, Double.toString(safe));
        this.intervalHours = safe;
        synchronized (this.scheduleLock) {
            this.reschedule();
        }
    }

    /**
     * Runs one backup now when an interval is enabled and no other run is active.
     * Returns true only when a backup completed.
     */
    public boolean runOnce() {
        if (this.closed || this.intervalHours <= 0) {
            return false;
        }
        if (!this.running.compareAndSet(false, true)) {
            return false;
        }
        try {
            Path created = this.job.run(this.destination);
            long now = System.currentTimeMillis();
            this.lastTime = now;
            this.lastResult = "success";
            this.lastPath = created == null ? "" : created.toString();
            this.record("success", this.lastPath, now);
            return true;
        } catch (RuntimeException error) {
            String message = error.getMessage();
            if (message == null) {
                message = error.toString();
            }
            long now = System.currentTimeMillis();
            this.lastTime = now;
            this.lastResult = "failed: " + message;
            this.record(this.lastResult, this.lastPath, now);
            return false;
        } finally {
            this.running.set(false);
        }
    }

    public void shutdown() {
        this.closed = true;
        synchronized (this.scheduleLock) {
            if (this.scheduled != null) {
                this.scheduled.cancel(false);
                this.scheduled = null;
            }
        }
        this.executor.shutdownNow();
        try {
            this.executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    private void record(String result, String path, long time) {
        try {
            this.settings.put(LAST_TIME, Long.toString(time));
            this.settings.put(LAST_RESULT, result);
            this.settings.put(LAST_PATH, path == null ? "" : path);
        } catch (RuntimeException error) {
            // Why: a closed database must not turn a finished backup into a failure.
        }
    }

    private void reschedule() {
        if (this.scheduled != null) {
            this.scheduled.cancel(false);
            this.scheduled = null;
        }
        if (this.closed || this.intervalHours <= 0) {
            return;
        }
        long delay = this.intervalMillis();
        this.scheduled = this.executor.schedule(new ScheduledRun(), delay, TimeUnit.MILLISECONDS);
    }

    private long intervalMillis() {
        double millis = this.intervalHours * 3600000.0;
        if (millis < 1.0) {
            return 1L;
        }
        if (millis > Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        return (long) millis;
    }

    private static double parseHours(String value) {
        try {
            double parsed = Double.parseDouble(value.trim());
            return parsed < 0 ? 0 : parsed;
        } catch (RuntimeException error) {
            return 0;
        }
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (RuntimeException error) {
            return 0L;
        }
    }

    private final class ScheduledRun implements Runnable {

        public void run() {
            try {
                BackupScheduler.this.runOnce();
            } finally {
                synchronized (BackupScheduler.this.scheduleLock) {
                    if (!BackupScheduler.this.closed) {
                        BackupScheduler.this.reschedule();
                    }
                }
            }
        }
    }

    private static final class ServiceBackupJob implements BackupJob {

        private final BackupService backups;

        ServiceBackupJob(BackupService backups) {
            this.backups = backups;
        }

        public Path run(Path destination) {
            return this.backups.backup(destination);
        }
    }

    private static final class BackupThreadFactory implements ThreadFactory {

        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "tetherolide-backup");
            thread.setDaemon(true);
            return thread;
        }
    }
}
