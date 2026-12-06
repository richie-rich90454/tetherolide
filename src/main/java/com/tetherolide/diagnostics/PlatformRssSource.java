package com.tetherolide.diagnostics;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Reads RSS from PowerShell on Windows and from /proc on Linux-style systems. */
public final class PlatformRssSource implements RssSource {

    private static final long WAIT_SECONDS = 10L;
    private static final long PAGE_BYTES = 4096L;
    private static final int MAX_OUTPUT_BYTES = 128;
    private static final String PROC_STATM = "/proc/self/statm";

    public long readRssBytes() {
        if (isWindows()) {
            return readWindowsBytes();
        }
        return readProcBytes();
    }

    /** True when this JVM runs on Windows and the PowerShell probe should be used. */
    public static boolean isWindows() {
        String os = System.getProperty("os.name", "");
        return os.toLowerCase(Locale.ROOT).indexOf("windows") >= 0;
    }

    private static long readWindowsBytes() {
        long pid = ProcessHandle.current().pid();
        if (pid <= 0L) {
            return -1L;
        }
        // Why: the pid is numeric, so this one token cannot inject a PowerShell command.
        String command = "(Get-Process -Id " + pid + ").WorkingSet64";
        List<String> argv = new ArrayList<String>();
        argv.add("powershell");
        argv.add("-NoLogo");
        argv.add("-NoProfile");
        argv.add("-NonInteractive");
        argv.add("-Command");
        argv.add(command);
        Process process;
        try {
            process = new ProcessBuilder(argv).start();
        } catch (IOException error) {
            return -1L;
        }
        boolean finished = false;
        try {
            finished = process.waitFor(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            return -1L;
        }
        if (!finished) {
            process.destroyForcibly();
            try {
                process.waitFor();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
            return -1L;
        }
        if (process.exitValue() != 0) {
            return -1L;
        }
        try {
            return parseWorkingSet64(readText(process.getInputStream()));
        } catch (IOException error) {
            return -1L;
        }
    }

    /** Parses the single numeric line from PowerShell; a negative value means failure. */
    public static long parseWorkingSet64(String text) {
        if (text == null) {
            return -1L;
        }
        String trimmed = text.trim();
        if (trimmed.length() == 0) {
            return -1L;
        }
        try {
            long value = Long.parseLong(trimmed);
            return value >= 0L ? value : -1L;
        } catch (NumberFormatException error) {
            return -1L;
        }
    }

    private static long readProcBytes() {
        Path status = Paths.get(PROC_STATM);
        if (!Files.isReadable(status)) {
            return -1L;
        }
        try {
            String line = new String(Files.readAllBytes(status), StandardCharsets.UTF_8).trim();
            String[] parts = line.split(" ");
            if (parts.length < 2) {
                return -1L;
            }
            long pages = Long.parseLong(parts[1]);
            return pages >= 0L ? pages * PAGE_BYTES : -1L;
        } catch (Exception error) {
            return -1L;
        }
    }

    private static String readText(InputStream stream) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[MAX_OUTPUT_BYTES];
        int total = 0;
        while (total < MAX_OUTPUT_BYTES) {
            int count = stream.read(buffer, 0, Math.min(buffer.length, MAX_OUTPUT_BYTES - total));
            if (count < 0) {
                break;
            }
            out.write(buffer, 0, count);
            total += count;
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
