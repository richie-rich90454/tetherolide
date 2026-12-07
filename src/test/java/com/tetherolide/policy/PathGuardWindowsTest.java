package com.tetherolide.policy;

import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Windows device names and alternate data streams stay outside the workspace. */
public final class PathGuardWindowsTest {

    @Test
    public void reservedDeviceNamesAreFlagged() {
        String[] names = {"NUL", "nul", "CON", "AUX", "PRN", "COM1", "LPT9",
            "NUL.txt", "con.log", "COM1.data", "LPT9."};
        for (int index = 0; index < names.length; index++) {
            Assertions.assertTrue(PathGuard.hasWindowsUnsafeSegment(names[index]), names[index]);
        }
    }

    @Test
    public void alternateDataStreamsAreFlagged() {
        Assertions.assertTrue(PathGuard.hasWindowsUnsafeSegment("file.txt:stream"));
        Assertions.assertTrue(PathGuard.hasWindowsUnsafeSegment("dir/file.txt:$DATA"));
        Assertions.assertTrue(PathGuard.hasWindowsUnsafeSegment("C:/dir/file.txt:stream"));
    }

    @Test
    public void normalPathsAreAccepted() {
        Assertions.assertFalse(PathGuard.hasWindowsUnsafeSegment("normal.txt"));
        Assertions.assertFalse(PathGuard.hasWindowsUnsafeSegment("C:/Users/test/file.txt"));
        Assertions.assertFalse(PathGuard.hasWindowsUnsafeSegment("conifer.txt"));
        Assertions.assertFalse(PathGuard.hasWindowsUnsafeSegment("COM10"));
        Assertions.assertFalse(PathGuard.hasWindowsUnsafeSegment("notes/console.log"));
    }

    @Test
    public void resolveWithinRejectsUnsafeNamesOnWindows(@TempDir Path directory) {
        Assumptions.assumeTrue(PathGuard.isWindows(), "Windows-only path rules");
        Assertions.assertNull(PathGuard.resolveWithin(directory, "NUL"));
        Assertions.assertNull(PathGuard.resolveWithin(directory, "file.txt:stream"));
        Assertions.assertNotNull(PathGuard.resolveWithin(directory, "notes.txt"));
    }
}
