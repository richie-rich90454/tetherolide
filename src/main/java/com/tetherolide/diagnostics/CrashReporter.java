package com.tetherolide.diagnostics;

import com.tetherolide.policy.ErrorText;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Writes bounded, secret-free crash reports under the data directory's crashes folder.
 *
 * <p>Reports are local only: nothing is uploaded. Each report is capped at
 * {@link #MAX_REPORT_BYTES} and the folder keeps at most {@link #MAX_REPORTS}
 * files, oldest removed first. Exception text passes through {@link ErrorText},
 * local path prefixes are redacted, and stack traces are truncated.</p>
 */
public final class CrashReporter {

    /** Hard cap for one report file. */
    public static final int MAX_REPORT_BYTES = 256 * 1024;
    /** Reports retained in the crashes folder. */
    public static final int MAX_REPORTS = 20;
    /** Folder name under the data directory. */
    public static final String REPORTS_FOLDER = "crashes";

    private static final String FILE_PREFIX = "crash-";
    private static final String FILE_SUFFIX = ".txt";
    private static final int MAX_MESSAGE_CHARS = 500;
    private static final int MAX_LINE_CHARS = 300;
    private static final int MAX_FRAMES = 80;
    private static final int MAX_CAUSES = 8;
    private static final int MAX_SUMMARY_CHARS = 160;
    private static final int SUMMARY_READ_BYTES = 4096;
    // Why: one Java char is at most three UTF-8 bytes, so this always fits the byte cap.
    private static final int MAX_REPORT_CHARS = MAX_REPORT_BYTES / 3;

    private static final DateTimeFormatter NAME_FORMAT =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.ROOT);
    private static final DateTimeFormatter DISPLAY_FORMAT =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT);

    private static ChainingHandler installedHandler;
    private static Thread.UncaughtExceptionHandler handlerBeforeInstall;

    private final Path reportsDirectory;
    private final String appVersion;
    private final RssSource rssSource;

    public CrashReporter(Path dataDirectory) {
        this(dataDirectory, defaultVersion(), new PlatformRssSource());
    }

    public CrashReporter(Path dataDirectory, String appVersionValue) {
        this(dataDirectory, appVersionValue, new PlatformRssSource());
    }

    public CrashReporter(Path dataDirectory, String appVersionValue, RssSource rssSourceValue) {
        if (dataDirectory == null) {
            throw new IllegalArgumentException("Data directory is required");
        }
        this.reportsDirectory = dataDirectory.resolve(REPORTS_FOLDER);
        this.appVersion = safeVersion(appVersionValue);
        this.rssSource = rssSourceValue;
    }

    public Path getReportsDirectory() {
        return reportsDirectory;
    }

    /**
     * Captures one uncaught failure. Returns the written file, or null when
     * nothing could be written; it never throws for ordinary I/O problems.
     */
    public Path report(Throwable error, Thread thread) {
        if (error == null) {
            return null;
        }
        synchronized (this) {
            Path temp = null;
            try {
                Files.createDirectories(reportsDirectory);
                String text = buildReport(error, thread);
                byte[] bytes = boundedBytes(text);
                Path target = nextFile();
                temp = target.resolveSibling(target.getFileName().toString() + ".tmp");
                Files.write(temp, bytes);
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                temp = null;
                rotate();
                return target;
            } catch (Exception failure) {
                deleteQuietly(temp);
                return null; // why: the temp report could not be finished
            }
        }
    }

    /** Captures a failure on the current thread. */
    public Path report(Throwable error) {
        return report(error, Thread.currentThread());
    }

    /** Recent reports, newest first, bounded to {@link #MAX_REPORTS}. */
    public List<CrashReport> listReports() {
        ArrayList<CrashReport> result = new ArrayList<CrashReport>();
        synchronized (this) {
            try {
                List<Path> files = listReportFiles();
                for (int index = files.size() - 1; index >= 0 && result.size() < MAX_REPORTS;
                        index--) {
                    Path file = files.get(index);
                    result.add(new CrashReport(file, readTimeMillis(file), readSummary(file)));
                }
            } catch (Exception error) {
                // Why: an unreadable folder means no reports, never a second crash.
            }
        }
        return result;
    }

    /** Deletes one report that lives in this reporter's folder. */
    public boolean delete(Path reportPath) {
        if (reportPath == null) {
            return false;
        }
        synchronized (this) {
            try {
                Path parent = reportPath.toAbsolutePath().normalize().getParent();
                if (parent == null
                        || !parent.equals(reportsDirectory.toAbsolutePath().normalize())) {
                    return false;
                }
                return Files.deleteIfExists(reportPath);
            } catch (Exception error) {
                return false;
            }
        }
    }

    /** Deletes every retained report and returns how many files were removed. */
    public int clear() {
        synchronized (this) {
            int removed = 0;
            try {
                List<Path> files = listReportFiles();
                for (int index = 0; index < files.size(); index++) {
                    if (Files.deleteIfExists(files.get(index))) {
                        removed++;
                    }
                }
            } catch (Exception error) {
                // Why: a partial clear still reports what was actually removed.
            }
            return removed;
        }
    }

    /**
     * Installs this reporter as the JVM default uncaught-exception handler,
     * chaining to the handler active now. Does nothing if already installed.
     */
    public static synchronized void installUncaughtHandler(CrashReporter reporter) {
        if (reporter == null || installedHandler != null) {
            return;
        }
        try {
            Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
            ChainingHandler handler = new ChainingHandler(reporter, previous);
            Thread.setDefaultUncaughtExceptionHandler(handler);
            handlerBeforeInstall = previous;
            installedHandler = handler;
        } catch (SecurityException error) {
            // Why: crash reporting is optional; a restricted runtime may forbid the swap.
        }
    }

    /** Restores the handler that was active before {@link #installUncaughtHandler}. */
    public static synchronized void removeUncaughtHandler() {
        if (installedHandler == null) {
            return;
        }
        try {
            Thread.setDefaultUncaughtExceptionHandler(handlerBeforeInstall);
        } catch (SecurityException error) {
            // Why: best effort; the fields are cleared either way.
        } finally {
            installedHandler = null;
            handlerBeforeInstall = null;
        }
    }

    private String buildReport(Throwable error, Thread thread) {
        StringBuilder builder = new StringBuilder();
        line(builder, "tetherolide crash report");
        line(builder, "time: " + LocalDateTime.now().format(DISPLAY_FORMAT));
        line(builder, "thread: " + threadName(thread));
        line(builder, "exception: " + error.getClass().getName());
        line(builder, "message: " + safeMessage(error.getMessage()));
        line(builder, "version: " + appVersion);
        line(builder, "os: " + systemProperty("os.name") + " " + systemProperty("os.version"));
        line(builder, "jvm: " + systemProperty("java.version")
            + " (" + systemProperty("java.vm.name") + ")");
        appendMemory(builder);
        line(builder, "stack:");
        appendStackTrace(builder, error);
        return builder.toString();
    }

    private void appendMemory(StringBuilder builder) {
        try {
            MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
            line(builder, "heap used: " + memory.getHeapMemoryUsage().getUsed());
            line(builder, "heap max: " + memory.getHeapMemoryUsage().getMax());
        } catch (RuntimeException error) {
            line(builder, "heap: unavailable");
        }
        long rss = cheapRssBytes();
        line(builder, rss > 0L ? "rss: " + rss : "rss: unavailable");
    }

    private long cheapRssBytes() {
        if (rssSource == null) {
            return -1L;
        }
        // Why: the Windows probe starts PowerShell, too expensive during a crash.
        if (PlatformRssSource.isWindows() && rssSource instanceof PlatformRssSource) {
            return -1L;
        }
        try {
            return rssSource.readRssBytes();
        } catch (RuntimeException error) {
            return -1L;
        }
    }

    private static void appendStackTrace(StringBuilder builder, Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < MAX_CAUSES; depth++) {
            if (depth > 0) {
                line(builder, "caused by: " + current.getClass().getName()
                    + ": " + safeMessage(current.getMessage()));
            }
            StackTraceElement[] frames = current.getStackTrace();
            int limit = Math.min(frames.length, MAX_FRAMES);
            for (int index = 0; index < limit; index++) {
                line(builder, "  at " + frames[index].toString());
            }
            if (frames.length > limit) {
                line(builder, "  ... " + (frames.length - limit) + " more");
            }
            current = current.getCause();
        }
    }

    private static String threadName(Thread thread) {
        if (thread == null || thread.getName() == null) {
            return "unknown";
        }
        String safe = ErrorText.safe(thread.getName(), "[redacted-thread]");
        return bound(safe, MAX_LINE_CHARS);
    }

    /** Filters a message through ErrorText, redacts local paths, and bounds it. */
    private static String safeMessage(String message) {
        if (message == null || message.trim().length() == 0) {
            return "";
        }
        String safe = ErrorText.safe(message, "[redacted]");
        safe = redactPaths(safe);
        safe = collapseWhitespace(safe);
        if (safe.length() > MAX_MESSAGE_CHARS) {
            safe = safe.substring(0, MAX_MESSAGE_CHARS) + "...";
        }
        return safe;
    }

    private static String redactPaths(String text) {
        String result = replaceIgnoreCase(text, System.getProperty("user.home"), "~");
        result = replaceIgnoreCase(result, System.getProperty("user.dir"), "<workdir>");
        return result;
    }

    private static String replaceIgnoreCase(String text, String target, String replacement) {
        if (target == null || target.length() < 3) {
            return text;
        }
        String lowered = text.toLowerCase(Locale.ROOT);
        String needle = target.toLowerCase(Locale.ROOT);
        if (lowered.length() != text.length()) {
            // Why: rare locale-sensitive expansions make index mapping unsafe; exact match then.
            return text.replace(target, replacement);
        }
        int at = lowered.indexOf(needle);
        if (at < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (at >= 0) {
            out.append(text, from, at).append(replacement);
            from = at + needle.length();
            at = lowered.indexOf(needle, from);
        }
        out.append(text, from, text.length());
        return out.toString();
    }

    private static String collapseWhitespace(String text) {
        StringBuilder out = new StringBuilder();
        boolean pendingSpace = false;
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (current == ' ' || current == '\n' || current == '\r' || current == '\t') {
                pendingSpace = out.length() > 0;
            } else {
                if (pendingSpace) {
                    out.append(' ');
                    pendingSpace = false;
                }
                out.append(current);
            }
        }
        return out.toString();
    }

    private static String systemProperty(String key) {
        try {
            String value = System.getProperty(key);
            return value == null ? "unknown" : bound(value, MAX_LINE_CHARS);
        } catch (SecurityException error) {
            return "unknown";
        }
    }

    private static String defaultVersion() {
        try {
            Package owner = CrashReporter.class.getPackage();
            String version = owner == null ? null : owner.getImplementationVersion();
            if (version != null && version.trim().length() > 0) {
                return version.trim();
            }
        } catch (RuntimeException error) {
            // fall through to the development marker
        }
        return "dev";
    }

    private static String safeVersion(String value) {
        if (value == null || value.trim().length() == 0) {
            return defaultVersion();
        }
        return bound(value.trim(), 64);
    }

    private static String bound(String value, int limit) {
        if (value == null) {
            return "";
        }
        if (value.length() > limit) {
            return value.substring(0, limit) + "...";
        }
        return value;
    }

    /** Appends one bounded line; stops once the whole report reaches its char cap. */
    private static void line(StringBuilder builder, String text) {
        if (builder.length() >= MAX_REPORT_CHARS) {
            return;
        }
        String value = text == null ? "" : text;
        if (value.length() > MAX_LINE_CHARS) {
            value = value.substring(0, MAX_LINE_CHARS) + "...";
        }
        int room = MAX_REPORT_CHARS - builder.length();
        if (value.length() + 1 > room) {
            builder.append(value, 0, Math.max(0, room - 1));
            builder.append('\n');
            return;
        }
        builder.append(value).append('\n');
    }

    private static byte[] boundedBytes(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= MAX_REPORT_BYTES) {
            return bytes;
        }
        String cut = text.substring(0, MAX_REPORT_CHARS);
        return cut.getBytes(StandardCharsets.UTF_8);
    }

    private Path nextFile() {
        String stamp = LocalDateTime.now().format(NAME_FORMAT);
        for (int attempt = 0; attempt < 1000; attempt++) {
            String name = FILE_PREFIX + stamp + "-" + pad3(attempt) + FILE_SUFFIX;
            Path candidate = reportsDirectory.resolve(name);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        return reportsDirectory.resolve(
            FILE_PREFIX + stamp + "-" + System.nanoTime() + FILE_SUFFIX);
    }

    private static String pad3(int value) {
        if (value < 10) {
            return "00" + value;
        }
        if (value < 100) {
            return "0" + value;
        }
        return Integer.toString(value);
    }

    private void rotate() throws IOException {
        List<Path> files = listReportFiles();
        int excess = files.size() - MAX_REPORTS;
        for (int index = 0; index < excess; index++) {
            Files.deleteIfExists(files.get(index));
        }
    }

    /** Report files sorted oldest first by their timestamp-bearing name. */
    private List<Path> listReportFiles() throws IOException {
        ArrayList<String> names = new ArrayList<String>();
        if (Files.isDirectory(reportsDirectory)) {
            DirectoryStream<Path> stream = Files.newDirectoryStream(reportsDirectory);
            try {
                for (Path file : stream) {
                    String name = file.getFileName().toString();
                    if (name.startsWith(FILE_PREFIX) && name.endsWith(FILE_SUFFIX)
                            && Files.isRegularFile(file)) {
                        names.add(name);
                    }
                }
            } finally {
                stream.close();
            }
        }
        Collections.sort(names);
        ArrayList<Path> paths = new ArrayList<Path>();
        for (int index = 0; index < names.size(); index++) {
            paths.add(reportsDirectory.resolve(names.get(index)));
        }
        return paths;
    }

    private static long readTimeMillis(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException error) {
            return 0L;
        }
    }

    /** Reads only the head of the file and returns the sanitized exception summary. */
    private static String readSummary(Path file) {
        try {
            byte[] buffer = new byte[SUMMARY_READ_BYTES];
            int total = 0;
            InputStream in = Files.newInputStream(file);
            try {
                int count = in.read(buffer, 0, buffer.length);
                while (count > 0 && total < buffer.length) {
                    total += count;
                    count = in.read(buffer, total, buffer.length - total);
                }
            } finally {
                in.close();
            }
            return summarize(new String(buffer, 0, total, StandardCharsets.UTF_8));
        } catch (Exception error) {
            return "";
        }
    }

    private static String summarize(String text) {
        String exception = "";
        String message = "";
        String[] lines = text.split("\n");
        for (int index = 0; index < lines.length && index < 16; index++) {
            String current = lines[index];
            if (current.startsWith("exception: ")) {
                exception = current.substring("exception: ".length());
            } else if (current.startsWith("message: ")) {
                message = current.substring("message: ".length());
            }
        }
        String summary = exception;
        if (message.length() > 0) {
            summary = summary.length() == 0 ? message : summary + ": " + message;
        }
        return bound(summary, MAX_SUMMARY_CHARS);
    }

    private static void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (Exception error) {
            // Why: cleanup must not hide the original write failure.
        }
    }

    /** Forwards a failure to the crash reporter and then to the previous handler. */
    static final class ChainingHandler implements Thread.UncaughtExceptionHandler {

        private final CrashReporter reporter;
        private final Thread.UncaughtExceptionHandler previous;

        ChainingHandler(CrashReporter reporterValue, Thread.UncaughtExceptionHandler previousValue) {
            this.reporter = reporterValue;
            this.previous = previousValue;
        }

        public void uncaughtException(Thread thread, Throwable error) {
            try {
                reporter.report(error, thread);
            } catch (Throwable ignored) {
                // Why: a crash reporter must never mask the original failure.
            }
            if (previous != null) {
                try {
                    previous.uncaughtException(thread, error);
                } catch (Throwable ignored) {
                    // Why: the previous handler is outside our control; swallow and stop.
                }
            }
        }
    }
}
