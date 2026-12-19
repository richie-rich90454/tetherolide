package com.tetherolide.policy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.Locale;

/** Shared path containment and command risk checks. */
public final class PathGuard {

    private static final String[] RESERVED_DEVICE_NAMES = {
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    };

    private PathGuard() {
    }

    public static boolean hasTraversal(String value) {
        if (value == null || value.length() == 0) {
            return false;
        }
        String normalized = value.replace('\\', '/');
        int start = 0;
        while (start <= normalized.length()) {
            int end = normalized.indexOf('/', start);
            if (end < 0) {
                end = normalized.length();
            }
            if (normalized.substring(start, end).equals("..")) {
                return true;
            }
            start = end + 1;
        }
        return false;
    }

    public static Path resolveWithin(Path workspace, String candidate) {
        if (workspace == null || candidate == null || candidate.trim().length() == 0 || hasTraversal(candidate)) {
            return null; // why: an unusable workspace or traversal attempt has no path
        }
        // Why: on Windows, NUL and file.txt:stream reach devices or hidden streams
        // outside the workspace even though the textual path stays inside it.
        if (isWindows() && hasWindowsUnsafeSegment(candidate)) {
            return null;
        }
        Path root;
        Path target;
        try {
            root = workspace.toRealPath();
            Path supplied;
            try {
                supplied = Paths.get(candidate);
            } catch (InvalidPathException error) {
                return null; // why: an invalid path string has no path
            }
            target = supplied.isAbsolute() ? supplied.normalize() : root.resolve(supplied).normalize();
        } catch (IOException error) {
            return null; // why: an unreadable root has no path
        }
        if (!target.startsWith(root)) {
            return null; // why: a target outside the root is rejected
        }
        return realTarget(root, target);
    }

    private static Path realTarget(Path root, Path target) {
        try {
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                Path real = target.toRealPath();
                return real.startsWith(root) ? real : null;
            }
            ArrayDeque<Path> missing = new ArrayDeque<Path>();
            Path existing = target;
            while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
                Path name = existing.getFileName();
                if (name == null) {
                    return null; // why: a path without a file name cannot be resolved
                }
                missing.addFirst(name);
                existing = existing.getParent();
            }
            if (existing == null) {
                return null; // why: no existing ancestor could be found
            }
            Path real = existing.toRealPath();
            if (!real.startsWith(root)) {
                return null; // why: a real path outside the root is rejected
            }
            while (!missing.isEmpty()) {
                real = real.resolve(missing.removeFirst());
            }
            return real;
        } catch (IOException error) {
            return null; // why: an IO failure means the path cannot be trusted
        }
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).indexOf("win") >= 0;
    }

    /**
     * Flags Windows device names (NUL, CON, COM1...) and alternate data streams
     * (a colon in any segment other than a leading drive letter).
     */
    static boolean hasWindowsUnsafeSegment(String candidate) {
        if (candidate == null || candidate.length() == 0) {
            return false;
        }
        String normalized = candidate.replace('\\', '/');
        int start = 0;
        while (start <= normalized.length()) {
            int end = normalized.indexOf('/', start);
            if (end < 0) {
                end = normalized.length();
            }
            String segment = normalized.substring(start, end);
            if (segment.length() > 0) {
                boolean driveLetter = start == 0 && segment.length() == 2
                        && Character.isLetter(segment.charAt(0)) && segment.charAt(1) == ':';
                if (!driveLetter) {
                    if (segment.indexOf(':') >= 0) {
                        return true;
                    }
                    if (isReservedWindowsName(segment)) {
                        return true;
                    }
                }
            }
            start = end + 1;
        }
        return false;
    }

    static boolean isReservedWindowsName(String segment) {
        String name = segment;
        int end = name.length();
        // Windows ignores trailing dots and spaces, so "NUL." still names the device.
        while (end > 0 && (name.charAt(end - 1) == '.' || name.charAt(end - 1) == ' ')) {
            end--;
        }
        name = name.substring(0, end);
        int dot = name.indexOf('.');
        if (dot >= 0) {
            // "NUL.txt" is still the NUL device.
            name = name.substring(0, dot);
        }
        name = name.toUpperCase(Locale.ROOT);
        for (int index = 0; index < RESERVED_DEVICE_NAMES.length; index++) {
            if (RESERVED_DEVICE_NAMES[index].equals(name)) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasShellRisk(String command) {
        if (command == null || command.length() == 0) {
            return false;
        }
        for (int index = 0; index < command.length(); index++) {
            char current = command.charAt(index);
            if (current == ';' || current == '|' || current == '&' || current == '>'
                    || current == '<' || current == '$' || current == '`'
                    || current == '\n' || current == '\r') {
                return true;
            }
        }
        return false;
    }
}
