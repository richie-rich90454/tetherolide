package com.tetherolide.storage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shared filesystem helpers for storage tests. */
final class StorageTestSupport {

    private StorageTestSupport() {
    }

    static Path tempDirectory(String prefix) throws IOException {
        return Files.createTempDirectory(prefix);
    }

    static void deleteTree(Path path) {
        deleteTree(path.toFile());
    }

    private static void deleteTree(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int index = 0; index < children.length; index++) {
                    deleteTree(children[index]);
                }
            }
        }
        file.delete();
    }
}
