package com.tetherolide.storage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Scheduling skip, overlap protection and rotation safety for automatic backups. */
public final class BackupSchedulerTest {

    @TempDir
    Path directory;

    private Database database;
    private SettingRepository settings;
    private BackupScheduler scheduler;

    @BeforeEach
    public void setUp() throws Exception {
        this.database = new Database(this.directory.resolve("database"));
        this.database.migrate();
        this.settings = new SettingRepository(this.database);
        this.scheduler = null;
    }

    @AfterEach
    public void tearDown() {
        if (this.scheduler != null) {
            this.scheduler.shutdown();
        }
        this.database.close();
    }

    @Test
    public void runIsSkippedWhenTheIntervalIsOff() throws Exception {
        CountingJob job = new CountingJob();
        this.scheduler = new BackupScheduler(this.settings, this.directory.resolve("backups"), job);

        Assertions.assertFalse(this.scheduler.runOnce());
        Assertions.assertEquals(0, job.calls);
        Assertions.assertFalse(Files.exists(this.directory.resolve("backups")));
    }

    @Test
    public void overlappingRunIsSkippedAndTheFirstStillCompletes() throws Exception {
        this.settings.put(BackupScheduler.INTERVAL_HOURS, "1");
        BlockingJob job = new BlockingJob();
        this.scheduler = new BackupScheduler(this.settings, this.directory.resolve("backups"), job);

        Thread worker = new Thread(new RunOnceWorker(this.scheduler));
        worker.start();
        Assertions.assertTrue(job.started.await(10, TimeUnit.SECONDS));

        Assertions.assertFalse(this.scheduler.runOnce(), "a second run must not overlap");

        job.release.countDown();
        worker.join(10000);
        Assertions.assertFalse(worker.isAlive());
        Assertions.assertEquals(1, job.calls);
    }

    @Test
    public void successfulRunIsRecordedInSettings() throws Exception {
        this.settings.put(BackupScheduler.INTERVAL_HOURS, "1");
        Path fake = this.directory.resolve("backups").resolve("backup-1");
        this.scheduler = new BackupScheduler(this.settings, this.directory.resolve("backups"),
                new FixedJob(fake));

        Assertions.assertTrue(this.scheduler.runOnce());
        Assertions.assertEquals("success", this.settings.get(BackupScheduler.LAST_RESULT, ""));
        Assertions.assertEquals(fake.toString(), this.settings.get(BackupScheduler.LAST_PATH, ""));
        Assertions.assertTrue(this.scheduler.getLastTime() > 0);
    }

    @Test
    public void failedRunIsRecordedWithoutThrowing() throws Exception {
        this.settings.put(BackupScheduler.INTERVAL_HOURS, "1");
        this.scheduler = new BackupScheduler(this.settings, this.directory.resolve("backups"),
                new FailingJob());

        Assertions.assertFalse(this.scheduler.runOnce());
        Assertions.assertTrue(
                this.settings.get(BackupScheduler.LAST_RESULT, "").startsWith("failed: disk full"));
    }

    @Test
    public void rotationNeverDeletesTheNewestValidBackup() throws Exception {
        BackupService service = new BackupService(this.database,
                this.directory.resolve("attachments"), 1);
        Path destination = this.directory.resolve("backups");
        Path first = service.backup(destination);

        // A crash-partial folder that sorts after every real backup.
        Path partial = destination.resolve("backup-zzzz");
        Files.createDirectories(partial);
        Files.write(partial.resolve("database.sql"), "half".getBytes(StandardCharsets.UTF_8));

        Path second = service.backup(destination);
        Assertions.assertTrue(Files.isDirectory(second), "newest valid backup was deleted");
        Assertions.assertFalse(Files.exists(first), "oldest backup should be rotated away");
    }

    private static final class CountingJob implements BackupScheduler.BackupJob {

        int calls;

        public Path run(Path destination) {
            this.calls++;
            return destination.resolve("backup-1");
        }
    }

    private static final class FixedJob implements BackupScheduler.BackupJob {

        private final Path result;

        FixedJob(Path value) {
            this.result = value;
        }

        public Path run(Path destination) {
            return this.result;
        }
    }

    private static final class FailingJob implements BackupScheduler.BackupJob {

        public Path run(Path destination) {
            throw new IllegalStateException("disk full");
        }
    }

    private static final class BlockingJob implements BackupScheduler.BackupJob {

        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        int calls;

        public Path run(Path destination) {
            this.calls++;
            this.started.countDown();
            try {
                this.release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
            return destination.resolve("backup-1");
        }
    }

    private static final class RunOnceWorker implements Runnable {

        private final BackupScheduler target;

        RunOnceWorker(BackupScheduler value) {
            this.target = value;
        }

        public void run() {
            this.target.runOnce();
        }
    }
}
