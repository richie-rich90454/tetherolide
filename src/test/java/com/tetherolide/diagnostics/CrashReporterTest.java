package com.tetherolide.diagnostics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Crash reports stay local, bounded, rotated, and free of secrets. */
public class CrashReporterTest {

    private Path directory;
    private CrashReporter reporter;
    private Thread.UncaughtExceptionHandler originalHandler;

    @BeforeEach
    public void setUp() throws Exception {
        CrashReporter.removeUncaughtHandler();
        this.originalHandler = Thread.getDefaultUncaughtExceptionHandler();
        this.directory = Files.createTempDirectory("tetherolide-crash-");
        this.reporter = new CrashReporter(this.directory, "1.2.3", new FixedRssSource(4096L));
    }

    @AfterEach
    public void tearDown() {
        CrashReporter.removeUncaughtHandler();
        Thread.setDefaultUncaughtExceptionHandler(this.originalHandler);
        deleteTree(this.directory);
    }

    @Test
    public void reportIsWrittenAndBounded() throws Exception {
        String huge = repeat("x", 5000);
        RuntimeException error = new RuntimeException(huge);

        Path path = this.reporter.report(error, Thread.currentThread());

        Assertions.assertNotNull(path);
        Assertions.assertTrue(Files.exists(path));
        Assertions.assertTrue(Files.size(path) <= CrashReporter.MAX_REPORT_BYTES);
        String content = read(path);
        Assertions.assertTrue(content.contains("tetherolide crash report"));
        Assertions.assertTrue(content.contains("exception: java.lang.RuntimeException"));
        Assertions.assertTrue(content.contains("version: 1.2.3"));
        Assertions.assertTrue(content.contains("heap used:"));
        Assertions.assertTrue(content.contains("rss: 4096"));
        Assertions.assertTrue(content.contains("thread: "));
        Assertions.assertTrue(content.contains("stack:"));
        Assertions.assertTrue(content.contains("..."));
        Assertions.assertFalse(content.contains(huge));
    }

    @Test
    public void rotationKeepsNewestReports() throws Exception {
        Path first = this.reporter.report(new RuntimeException("oldest"));
        Assertions.assertNotNull(first);
        for (int index = 0; index < CrashReporter.MAX_REPORTS + 4; index++) {
            this.reporter.report(new RuntimeException("later " + index));
        }

        Assertions.assertFalse(Files.exists(first));
        Assertions.assertEquals(CrashReporter.MAX_REPORTS, this.reporter.listReports().size());
    }

    @Test
    public void secretBearingMessageIsSanitized() throws Exception {
        String secret = "sk-live-SECRET-123456";
        RuntimeException error =
            new RuntimeException("login failed api_key=" + secret + " for user bob");

        Path path = this.reporter.report(error);

        Assertions.assertNotNull(path);
        String content = read(path);
        Assertions.assertFalse(content.contains(secret));
        Assertions.assertFalse(content.contains("api_key"));
        Assertions.assertTrue(content.contains("message: [redacted]"));
    }

    @Test
    public void localHomePathIsRedacted() throws Exception {
        String home = System.getProperty("user.home");
        RuntimeException error = new RuntimeException("cannot open " + home + "\\notes.txt");

        Path path = this.reporter.report(error);

        Assertions.assertNotNull(path);
        String content = read(path);
        Assertions.assertFalse(content.contains(home));
        Assertions.assertTrue(content.contains("~"));
    }

    @Test
    public void listDeleteAndClearReports() throws Exception {
        this.reporter.report(new RuntimeException("first"));
        this.reporter.report(new IllegalStateException("second"));

        List<CrashReport> reports = this.reporter.listReports();
        Assertions.assertEquals(2, reports.size());
        Assertions.assertTrue(reports.get(0).getSummary()
            .startsWith("java.lang.IllegalStateException"));
        Assertions.assertTrue(reports.get(0).getTimeMillis() > 0L);

        Assertions.assertTrue(this.reporter.delete(reports.get(0).getPath()));
        Assertions.assertEquals(1, this.reporter.listReports().size());
        Assertions.assertFalse(
            this.reporter.delete(this.directory.resolve("somewhere-else.txt")));

        Assertions.assertEquals(1, this.reporter.clear());
        Assertions.assertTrue(this.reporter.listReports().isEmpty());
    }

    @Test
    public void uncaughtHandlerChainsAndWrites() {
        CountingHandler counting = new CountingHandler();
        Thread.setDefaultUncaughtExceptionHandler(counting);
        CrashReporter.installUncaughtHandler(this.reporter);

        Thread.UncaughtExceptionHandler installed =
            Thread.getDefaultUncaughtExceptionHandler();
        Assertions.assertNotSame(counting, installed);

        installed.uncaughtException(Thread.currentThread(), new RuntimeException("boom"));

        Assertions.assertEquals(1, counting.count());
        Assertions.assertEquals(1, this.reporter.listReports().size());

        CrashReporter.removeUncaughtHandler();
        Assertions.assertSame(counting, Thread.getDefaultUncaughtExceptionHandler());
    }

    @Test
    public void handlerSwallowsReporterFailureAndStillChains() throws Exception {
        Path broken = Files.createDirectories(this.directory.resolve("broken"));
        Files.write(broken.resolve(CrashReporter.REPORTS_FOLDER),
            "not a directory".getBytes(StandardCharsets.UTF_8));
        CrashReporter brokenReporter =
            new CrashReporter(broken, "1.0", new FixedRssSource(0L));

        CountingHandler counting = new CountingHandler();
        Thread.setDefaultUncaughtExceptionHandler(counting);
        CrashReporter.installUncaughtHandler(brokenReporter);
        Thread.UncaughtExceptionHandler installed =
            Thread.getDefaultUncaughtExceptionHandler();

        installed.uncaughtException(Thread.currentThread(), new RuntimeException("boom"));

        Assertions.assertEquals(1, counting.count());
        Assertions.assertTrue(brokenReporter.listReports().isEmpty());
    }

    @Test
    public void handledExceptionWritesNoReport() {
        CountingHandler counting = new CountingHandler();
        Thread.setDefaultUncaughtExceptionHandler(counting);
        CrashReporter.installUncaughtHandler(this.reporter);

        try {
            throw new RuntimeException("handled");
        } catch (RuntimeException expected) {
            Assertions.assertEquals("handled", expected.getMessage());
        }

        Assertions.assertTrue(this.reporter.listReports().isEmpty());
        Assertions.assertEquals(0, counting.count());
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String repeat(String value, int count) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < count; index++) {
            builder.append(value);
        }
        return builder.toString();
    }

    private static void deleteTree(Path root) {
        if (root == null) {
            return;
        }
        try {
            if (Files.isDirectory(root)) {
                DirectoryStream<Path> stream = Files.newDirectoryStream(root);
                try {
                    for (Path child : stream) {
                        deleteTree(child);
                    }
                } finally {
                    stream.close();
                }
            }
            Files.deleteIfExists(root);
        } catch (IOException error) {
            // Why: test cleanup must not hide the test result.
        }
    }

    private static final class FixedRssSource implements RssSource {

        private final long bytes;

        FixedRssSource(long value) {
            this.bytes = value;
        }

        public long readRssBytes() {
            return this.bytes;
        }
    }

    private static final class CountingHandler implements Thread.UncaughtExceptionHandler {

        private int count;

        public void uncaughtException(Thread thread, Throwable error) {
            this.count++;
        }

        int count() {
            return this.count;
        }
    }
}
