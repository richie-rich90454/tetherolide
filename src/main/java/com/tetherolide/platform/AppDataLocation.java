package com.tetherolide.platform;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves the per-user application data directory for the current operating system.
 *
 * <p>Installed mode uses the standard OS location. Portable mode keeps an explicitly
 * supplied directory, including a relative one, through the
 * {@code tetherolide.data.dir} system property.</p>
 */
public class AppDataLocation {

    public static final String OVERRIDE_PROPERTY = "tetherolide.data.dir";
    public static final String WINDOWS_APP_NAME = "Tetherolide";
    public static final String MAC_APP_NAME = "Tetherolide";
    public static final String LINUX_APP_NAME = "tetherolide";

    private final String osName;
    private final String userHome;
    private final Map<String, String> environment;

    public static AppDataLocation detect() {
        return new AppDataLocation(
            System.getProperty("os.name", ""),
            System.getProperty("user.home", ""),
            System.getenv());
    }

    public AppDataLocation(String osNameValue, String userHomeValue,
                           Map<String, String> environmentValue) {
        this.osName = osNameValue == null ? "" : osNameValue;
        this.userHome = userHomeValue == null ? "" : userHomeValue;
        this.environment = environmentValue;
    }

    /** The portable override wins first so an existing relative data directory is kept. */
    public Path resolve() {
        return resolve(System.getProperty(OVERRIDE_PROPERTY));
    }

    public Path resolve(String override) {
        if (override != null && override.length() > 0) {
            return Paths.get(override);
        }
        if (isWindows()) {
            String appData = environment("APPDATA");
            if (appData != null && appData.length() > 0) {
                return Paths.get(appData, WINDOWS_APP_NAME);
            }
            return Paths.get(userHome, "AppData", "Roaming", WINDOWS_APP_NAME);
        }
        if (isMac()) {
            return Paths.get(userHome, "Library", "Application Support", MAC_APP_NAME);
        }
        String xdgDataHome = environment("XDG_DATA_HOME");
        if (xdgDataHome != null && xdgDataHome.length() > 0) {
            return Paths.get(xdgDataHome, LINUX_APP_NAME);
        }
        return Paths.get(userHome, ".local", "share", LINUX_APP_NAME);
    }

    public boolean isWindows() {
        return osName.toLowerCase(Locale.ROOT).startsWith("windows");
    }

    public boolean isMac() {
        String lower = osName.toLowerCase(Locale.ROOT);
        return lower.startsWith("mac") || lower.contains("darwin");
    }

    private String environment(String key) {
        if (environment == null) {
            return null; // why: no environment map was provided
        }
        return environment.get(key);
    }
}
