package com.tetherolide.policy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Contained access never reads, writes, deletes or walks through a swapped link. */
public final class SecurePathAccessTest {

    @TempDir
    Path workspace;

    @TempDir
    Path outsideRoot;

    private SecurePathAccess open() throws IOException {
        return SecurePathAccess.open(this.workspace);
    }

    private void symbolicLink(Path link, Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (IOException error) {
            Assumptions.assumeTrue(false, "symbolic links are unavailable: " + error.getMessage());
        } catch (UnsupportedOperationException error) {
            Assumptions.assumeTrue(false, "symbolic links are unavailable");
        }
    }

    private void assertReadFails(SecurePathAccess access, Path target, long maxBytes) {
        boolean failed = false;
        try {
            access.readAll(target, maxBytes);
        } catch (IOException expected) {
            failed = true;
        }
        Assertions.assertTrue(failed, "read should have been rejected: " + target);
    }

    private String text(byte[] data) {
        return new String(data, StandardCharsets.UTF_8);
    }

    @Test
    public void readsExistingFileAndRejectsMissingAndOversized() throws Exception {
        Files.write(this.workspace.resolve("notes.txt"), "hello".getBytes(StandardCharsets.UTF_8));
        try (SecurePathAccess access = open()) {
            Path target = access.resolve("notes.txt");
            Assertions.assertNotNull(target);
            Assertions.assertEquals("hello", text(access.readAll(target, 1024)));

            Path missing = access.resolve("missing.txt");
            Assertions.assertNotNull(missing);
            assertReadFails(access, missing, 1024);

            assertReadFails(access, target, 3);
        }
    }

    @Test
    public void finalComponentSymlinkSwappedAfterResolutionFails() throws Exception {
        Path victim = this.workspace.resolve("victim.txt");
        Files.write(victim, "inside".getBytes(StandardCharsets.UTF_8));
        Path secret = this.outsideRoot.resolve("secret.txt");
        Files.write(secret, "outside-secret".getBytes(StandardCharsets.UTF_8));
        try (SecurePathAccess access = open()) {
            Path resolved = access.resolve("victim.txt");
            Assertions.assertNotNull(resolved);

            Files.delete(victim);
            symbolicLink(victim, secret);

            boolean failed = false;
            try {
                byte[] data = access.readAll(resolved, 1024);
                Assertions.assertFalse(text(data).contains("outside-secret"),
                        "read exposed content outside the workspace");
            } catch (IOException expected) {
                failed = true;
            }
            Assertions.assertTrue(failed, "read followed a swapped final-component symlink");
        }
    }

    @Test
    public void parentDirectorySwappedToSymlinkFailsWhenAnchored() throws Exception {
        Path directory = Files.createDirectories(this.workspace.resolve("sub"));
        Files.write(directory.resolve("data.txt"), "inside".getBytes(StandardCharsets.UTF_8));
        Path secretDirectory = Files.createDirectories(this.outsideRoot.resolve("outside-dir"));
        Files.write(secretDirectory.resolve("data.txt"),
                "outside-secret".getBytes(StandardCharsets.UTF_8));
        try (SecurePathAccess access = open()) {
            Path resolved = access.resolve("sub/data.txt");
            Assertions.assertNotNull(resolved);

            Files.move(directory, this.workspace.resolve("sub-old"));
            symbolicLink(directory, secretDirectory);

            Assumptions.assumeTrue(access.isAnchored(),
                    "strict assertion needs SecureDirectoryStream support");
            assertReadFails(access, resolved, 1024);
        }
    }

    @Test
    public void parentDirectorySwapNeverExposesOutsideContent() throws Exception {
        Path directory = Files.createDirectories(this.workspace.resolve("sub"));
        Files.write(directory.resolve("data.txt"), "inside".getBytes(StandardCharsets.UTF_8));
        Path secretDirectory = Files.createDirectories(this.outsideRoot.resolve("outside-dir"));
        Files.write(secretDirectory.resolve("data.txt"),
                "outside-secret".getBytes(StandardCharsets.UTF_8));
        try (SecurePathAccess access = open()) {
            Path resolved = access.resolve("sub/data.txt");
            Assertions.assertNotNull(resolved);

            Files.move(directory, this.workspace.resolve("sub-old"));
            symbolicLink(directory, secretDirectory);

            boolean failed = false;
            try {
                String content = text(access.readAll(resolved, 1024));
                Assertions.assertFalse(content.contains("outside-secret"),
                        "read exposed content outside the workspace");
            } catch (IOException expected) {
                failed = true;
            }
            Assertions.assertTrue(failed, "static parent swap was not rejected");
        }
    }

    @Test
    public void deletingASymlinkDoesNotDeleteItsTarget() throws Exception {
        Path target = this.outsideRoot.resolve("keep.txt");
        Files.write(target, "keep".getBytes(StandardCharsets.UTF_8));
        Path link = this.workspace.resolve("link.txt");
        symbolicLink(link, target);
        try (SecurePathAccess access = open()) {
            boolean failed = false;
            try {
                access.delete(link);
            } catch (IOException expected) {
                failed = true;
            }
            Assertions.assertTrue(failed, "delete accepted a symlink path");
            Assertions.assertTrue(Files.exists(target), "delete removed the symlink target");
            Assertions.assertEquals("keep", new String(Files.readAllBytes(target),
                    StandardCharsets.UTF_8));
        }
    }

    @Test
    public void movingThroughASymlinkedParentFails() throws Exception {
        Path source = this.workspace.resolve("source.txt");
        Files.write(source, "source".getBytes(StandardCharsets.UTF_8));
        Path outsideDirectory = Files.createDirectories(this.outsideRoot.resolve("move-dir"));
        Path linkParent = this.workspace.resolve("moved");
        symbolicLink(linkParent, outsideDirectory);
        try (SecurePathAccess access = open()) {
            Assertions.assertNull(access.resolve("moved/target.txt"));
            boolean failed = false;
            try {
                access.move(source, linkParent.resolve("target.txt"));
            } catch (IOException expected) {
                failed = true;
            }
            Assertions.assertTrue(failed, "move went through a symlinked parent");
            Assertions.assertFalse(Files.exists(outsideDirectory.resolve("target.txt")));
        }
    }

    @Test
    public void writingThroughASymlinkedParentFails() throws Exception {
        Path outsideDirectory = Files.createDirectories(this.outsideRoot.resolve("write-dir"));
        Path linkParent = this.workspace.resolve("written");
        symbolicLink(linkParent, outsideDirectory);
        try (SecurePathAccess access = open()) {
            boolean failed = false;
            try {
                access.writeAtomic(linkParent.resolve("written.txt"),
                        "payload".getBytes(StandardCharsets.UTF_8));
            } catch (IOException expected) {
                failed = true;
            }
            Assertions.assertTrue(failed, "write went through a symlinked parent");
            Assertions.assertFalse(Files.exists(outsideDirectory.resolve("written.txt")));
        }
    }

    @Test
    public void listingDoesNotDescendIntoSymlinkedDirectories() throws Exception {
        Path outsideDirectory = Files.createDirectories(this.outsideRoot.resolve("outside-dir"));
        Files.write(outsideDirectory.resolve("secret.txt"), "secret".getBytes(StandardCharsets.UTF_8));
        symbolicLink(this.workspace.resolve("linked-dir"), outsideDirectory);
        Files.write(this.workspace.resolve("plain.txt"), "plain".getBytes(StandardCharsets.UTF_8));
        try (SecurePathAccess access = open()) {
            List<String> names = access.list(access.root(), 100);
            Assertions.assertTrue(names.contains("plain.txt"), names.toString());
            Assertions.assertFalse(names.contains("linked-dir/"), names.toString());
            Assertions.assertFalse(names.contains("secret.txt"), names.toString());
        }
    }

    @Test
    public void walkingDoesNotVisitFilesBehindSymlinkedDirectories() throws Exception {
        Path outsideDirectory = Files.createDirectories(this.outsideRoot.resolve("outside-dir"));
        Path secret = outsideDirectory.resolve("secret.txt");
        Files.write(secret, "secret".getBytes(StandardCharsets.UTF_8));
        symbolicLink(this.workspace.resolve("linked-dir"), outsideDirectory);
        Files.write(this.workspace.resolve("inside.txt"), "inside".getBytes(StandardCharsets.UTF_8));
        try (SecurePathAccess access = open()) {
            RecordingVisitor visitor = new RecordingVisitor();
            access.walk(access.root(), visitor);
            Assertions.assertTrue(visitor.files.contains(access.root().resolve("inside.txt")),
                    visitor.files.toString());
            Assertions.assertFalse(visitor.files.contains(secret), visitor.files.toString());
            for (int index = 0; index < visitor.files.size(); index++) {
                Assertions.assertFalse(visitor.files.get(index).startsWith(this.outsideRoot),
                        visitor.files.get(index).toString());
            }
        }
    }

    /** Collects every directory and file the walk reports. */
    private static final class RecordingVisitor implements SecurePathAccess.WalkVisitor {

        private final List<Path> directories = new ArrayList<Path>();
        private final List<Path> files = new ArrayList<Path>();

        public boolean visitDirectory(Path directory) {
            this.directories.add(directory);
            return true;
        }

        public boolean visitFile(Path file, BasicFileAttributes attributes) {
            this.files.add(file);
            return true;
        }
    }
}
