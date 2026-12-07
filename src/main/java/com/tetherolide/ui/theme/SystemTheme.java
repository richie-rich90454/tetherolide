package com.tetherolide.ui.theme;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Detects the operating system's light or dark preference with bounded work. */
public final class SystemTheme {

    private static final int MAX_OUTPUT_BYTES = 4096;
    private static final long TIMEOUT_MILLIS = 1500L;

    private static volatile Boolean light;

    private SystemTheme() {
    }

    /** Runs detection once; call this off the JavaFX thread, for example from init(). */
    public static void warm() {
        if (light != null) {
            return;
        }
        boolean detected = false;
        try {
            detected = detect();
        } catch (RuntimeException error) {
            detected = false;
        }
        light = Boolean.valueOf(detected);
    }

    public static boolean isLight() {
        Boolean value = light;
        return value != null && value.booleanValue();
    }

    public static boolean isDetected() {
        return light != null;
    }

    static boolean detect() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.indexOf("win") >= 0) {
            String output = run(new String[] {"reg", "query",
                "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                "/v", "AppsUseLightTheme"});
            return parseWindows(output);
        }
        if (os.indexOf("mac") >= 0) {
            String output = run(new String[] {"defaults", "read", "-g", "AppleInterfaceStyle"});
            return parseMac(output);
        }
        String output = run(new String[] {"gsettings", "get",
            "org.gnome.desktop.interface", "color-scheme"});
        if (output.length() == 0) {
            output = run(new String[] {"gsettings", "get",
                "org.gnome.desktop.interface", "gtk-theme"});
        }
        if (output.length() == 0) {
            output = System.getenv("GTK_THEME");
        }
        return parseLinux(output);
    }

    static boolean parseWindows(String output) {
        if (output == null) {
            return false;
        }
        String lowered = output.toLowerCase(Locale.ROOT);
        int marker = lowered.indexOf("appsuselighttheme");
        if (marker < 0) {
            return false;
        }
        String tail = lowered.substring(marker);
        return tail.indexOf("0x1") >= 0 || tail.indexOf(" 1") >= 0;
    }

    static boolean parseMac(String output) {
        if (output == null) {
            return true;
        }
        return output.toLowerCase(Locale.ROOT).indexOf("dark") < 0;
    }

    static boolean parseLinux(String output) {
        if (output == null || output.length() == 0) {
            return false;
        }
        String lowered = output.toLowerCase(Locale.ROOT);
        if (lowered.indexOf("dark") >= 0) {
            return false;
        }
        return lowered.indexOf("light") >= 0 || lowered.indexOf("default") >= 0;
    }

    private static String run(String[] command) {
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            process = builder.start();
            String output = readBounded(process.getInputStream());
            if (!process.waitFor(TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
            }
            return output;
        } catch (IOException error) {
            return "";
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return "";
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static String readBounded(InputStream stream) throws IOException {
        StringBuilder text = new StringBuilder();
        byte[] chunk = new byte[512];
        int count = stream.read(chunk);
        while (count >= 0 && text.length() < MAX_OUTPUT_BYTES) {
            text.append(new String(chunk, 0, count, StandardCharsets.UTF_8));
            count = stream.read(chunk);
        }
        return text.toString();
    }
}
