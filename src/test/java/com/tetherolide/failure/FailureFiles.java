package com.tetherolide.failure;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

/** Temporary filesystem helpers for failure-injection tests. */
public final class FailureFiles {

    private static final int BLOCK_BYTES = 65536;

    private FailureFiles() {
    }

    public static Path newDirectory(String prefix) throws IOException {
        return Files.createTempDirectory(prefix);
    }

    /** Writes a large file one fixed block at a time so the test never holds it in memory. */
    public static void writeFilled(Path target, int sizeBytes) throws IOException {
        byte[] block = new byte[BLOCK_BYTES];
        for (int index = 0; index < block.length; index++) {
            block[index] = (byte) (index % 251);
        }
        OutputStream output = Files.newOutputStream(target);
        try {
            int written = 0;
            while (written < sizeBytes) {
                int count = Math.min(block.length, sizeBytes - written);
                output.write(block, 0, count);
                written += count;
            }
        } finally {
            output.close();
        }
    }

    public static void delete(Path directory) {
        if (directory == null) {
            return;
        }
        try {
            Files.walkFileTree(directory, new DeleteVisitor());
        } catch (IOException ignored) {
            // Cleanup must not hide the failure under test.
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
