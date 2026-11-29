package com.tetherolide.policy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;

/** Shared path containment and command risk checks. */
public final class PathGuard {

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
                return null;
            }
            target = supplied.isAbsolute() ? supplied.normalize() : root.resolve(supplied).normalize();
        } catch (IOException error) {
            return null;
        }
        if (!target.startsWith(root)) {
            return null;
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
                    return null;
                }
                missing.addFirst(name);
                existing = existing.getParent();
            }
            if (existing == null) {
                return null;
            }
            Path real = existing.toRealPath();
            if (!real.startsWith(root)) {
                return null;
            }
            while (!missing.isEmpty()) {
                real = real.resolve(missing.removeFirst());
            }
            return real;
        } catch (IOException error) {
            return null;
        }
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
