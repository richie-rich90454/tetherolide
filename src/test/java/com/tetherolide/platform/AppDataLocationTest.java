package com.tetherolide.platform;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class AppDataLocationTest {

    private static Map<String, String> environment(String... pairs) {
        Map<String, String> values = new HashMap<String, String>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            values.put(pairs[index], pairs[index + 1]);
        }
        return values;
    }

    @Test
    public void windowsUsesAppData() {
        AppDataLocation location = new AppDataLocation("Windows 10", "C:\\Users\\ada",
            environment("APPDATA", "C:\\Users\\ada\\AppData\\Roaming"));
        Assertions.assertEquals(
            Paths.get("C:\\Users\\ada\\AppData\\Roaming", "Tetherolide"),
            location.resolve());
    }

    @Test
    public void windowsFallsBackToUserHomeWithoutAppData() {
        AppDataLocation location = new AppDataLocation("Windows 11", "C:\\Users\\ada",
            environment());
        Assertions.assertEquals(
            Paths.get("C:\\Users\\ada", "AppData", "Roaming", "Tetherolide"),
            location.resolve());
    }

    @Test
    public void macUsesApplicationSupport() {
        AppDataLocation location = new AppDataLocation("Mac OS X", "/Users/ada", environment());
        Assertions.assertEquals(
            Paths.get("/Users/ada", "Library", "Application Support", "Tetherolide"),
            location.resolve());
    }

    @Test
    public void linuxUsesXdgDataHome() {
        AppDataLocation location = new AppDataLocation("Linux", "/home/ada",
            environment("XDG_DATA_HOME", "/home/ada/custom-data"));
        Assertions.assertEquals(
            Paths.get("/home/ada/custom-data", "tetherolide"),
            location.resolve());
    }

    @Test
    public void linuxFallsBackToLocalShare() {
        AppDataLocation location = new AppDataLocation("Linux", "/home/ada", environment());
        Assertions.assertEquals(
            Paths.get("/home/ada", ".local", "share", "tetherolide"),
            location.resolve());
    }

    @Test
    public void portableOverrideKeepsRelativeDirectory() {
        AppDataLocation location = new AppDataLocation("Windows 10", "C:\\Users\\ada",
            environment("APPDATA", "C:\\Users\\ada\\AppData\\Roaming"));
        Path resolved = location.resolve("portable-data");
        Assertions.assertEquals(Paths.get("portable-data"), resolved);
        Assertions.assertFalse(resolved.isAbsolute());
    }

    @Test
    public void emptyOverrideFallsThroughToPlatformLocation() {
        AppDataLocation location = new AppDataLocation("Linux", "/home/ada", environment());
        Assertions.assertEquals(
            Paths.get("/home/ada", ".local", "share", "tetherolide"),
            location.resolve(""));
    }

    @Test
    public void nullEnvironmentIsTreatedAsEmpty() {
        AppDataLocation location = new AppDataLocation("Linux", "/home/ada", null);
        Assertions.assertEquals(
            Paths.get("/home/ada", ".local", "share", "tetherolide"),
            location.resolve());
    }
}
