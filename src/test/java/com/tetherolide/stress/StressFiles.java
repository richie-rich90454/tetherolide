package com.tetherolide.stress;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

/** Temporary-directory helpers shared by the stress tests. */
public final class StressFiles {

    private StressFiles() {
    }

    public static Path newDirectory(String prefix) throws IOException {
        return Files.createTempDirectory(prefix);
    }

    public static void delete(Path directory) {
        if (directory == null) {
            return;
        }
        try {
            Files.walkFileTree(directory, new DeleteVisitor());
        } catch (IOException ignored) {
            // Cleanup failure must not mask a test failure.
        }
    }

    private static class DeleteVisitor extends SimpleFileVisitor<Path> {

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
            Files.deleteIfExists(file);
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path directory, IOException error) throws IOException {
            Files.deleteIfExists(directory);
            return FileVisitResult.CONTINUE;
        }
    }
}
