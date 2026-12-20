package com.tetherolide.policy;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * File access that stays inside one real workspace root even when links are
 * swapped between a containment check and the file open.
 *
 * <p>Two strategies are used:
 *
 * <ul>
 *   <li><b>Anchored descent</b> when the provider offers
 *       {@link SecureDirectoryStream} (for example Linux and macOS). The real
 *       workspace root is opened once and every operation descends component by
 *       component with {@code NOFOLLOW_LINKS}. Reads, writes, deletes, moves,
 *       listings and walks then run against the already-open parent handle, so a
 *       link swapped in later cannot redirect the operation outside the root.</li>
 *   <li><b>Re-checked fallback</b> for providers without secure directory
 *       streams (the Windows default provider). Each operation re-runs
 *       {@link PathGuard#resolveWithin} and requires the result to equal the
 *       requested path, verifies every parent component is a plain directory
 *       with {@code NOFOLLOW} attributes, and opens the leaf with
 *       {@code NOFOLLOW_LINKS}. Writes keep the temporary-file plus atomic move
 *       pattern.</li>
 * </ul>
 *
 * <p><b>Residual risk in the fallback.</b> The fallback closes the common
 * static-link cases but cannot remove the check-to-syscall window: a link
 * swapped in after the last verification and before the operating system opens
 * the leaf can still redirect that single call. Reads therefore re-check after
 * reading and discard the data if the path no longer resolves to the same
 * location. Deletes, moves and writes cannot be undone that way and rely on the
 * pre-call verification only. On providers with secure directory streams this
 * window does not exist.
 */
public final class SecurePathAccess implements Closeable {

    /** Receives entries during a link-free walk. Returning false stops the walk. */
    public interface WalkVisitor {
        boolean visitDirectory(Path directory);

        boolean visitFile(Path file, BasicFileAttributes attributes);
    }

    private static final int BUFFER_SIZE = 8192;

    private final Path workspace;
    private final Path root;
    private final SecureDirectoryStream<Path> rootStream;

    private SecurePathAccess(Path workspaceValue, Path rootValue, SecureDirectoryStream<Path> rootStreamValue) {
        this.workspace = workspaceValue;
        this.root = rootValue;
        this.rootStream = rootStreamValue;
    }

    @SuppressWarnings("unchecked")
    public static SecurePathAccess open(Path workspace) throws IOException {
        if (workspace == null) {
            throw new IllegalArgumentException("workspace is required");
        }
        Path absolute = workspace.toAbsolutePath().normalize();
        Path realRoot = absolute.toRealPath();
        SecureDirectoryStream<Path> secure = null;
        DirectoryStream<Path> stream = Files.newDirectoryStream(realRoot);
        if (stream instanceof SecureDirectoryStream) {
            secure = (SecureDirectoryStream<Path>) stream;
        } else {
            stream.close();
        }
        return new SecurePathAccess(absolute, realRoot, secure);
    }

    public boolean isAnchored() {
        return this.rootStream != null;
    }

    public Path root() {
        return this.root;
    }

    /** Same containment semantics as {@link PathGuard#resolveWithin}, or null. */
    public Path resolve(String candidate) {
        Path resolved = PathGuard.resolveWithin(this.workspace, candidate);
        if (resolved == null || !resolved.startsWith(this.root)) {
            return null; // why: an unresolved or escaping path is denied
        }
        return resolved;
    }

    public boolean isRegularFile(Path target) {
        try {
            BasicFileAttributes attributes = attributes(target);
            return attributes.isRegularFile();
        } catch (IOException error) {
            return false;
        }
    }

    public boolean isDirectory(Path target) {
        try {
            BasicFileAttributes attributes = attributes(target);
            return attributes.isDirectory();
        } catch (IOException error) {
            return false;
        }
    }

    public long size(Path target) throws IOException {
        return attributes(target).size();
    }

    public byte[] readAll(Path target, long maxBytes) throws IOException {
        if (this.rootStream != null) {
            return readAnchored(target, maxBytes);
        }
        return readFallback(target, maxBytes);
    }

    public void writeAtomic(Path target, byte[] content) throws IOException {
        if (this.rootStream != null) {
            writeAnchored(target, content);
        } else {
            writeFallback(target, content);
        }
    }

    public void delete(Path target) throws IOException {
        if (this.rootStream != null) {
            deleteAnchored(target);
        } else {
            deleteFallback(target);
        }
    }

    public void move(Path source, Path target) throws IOException {
        if (source.equals(target)) {
            return;
        }
        if (this.rootStream != null) {
            moveAnchored(source, target);
        } else {
            moveFallback(source, target);
        }
    }

    /** Names in one directory; real subdirectories end with a slash. */
    public List<String> list(Path directory, int maxEntries) throws IOException {
        if (this.rootStream != null) {
            return listAnchored(directory, maxEntries);
        }
        return listFallback(directory, maxEntries);
    }

    /** Walks without ever following a link. */
    public void walk(Path start, WalkVisitor visitor) throws IOException {
        if (this.rootStream != null) {
            walkAnchored(start, visitor);
        } else {
            walkFallbackChecked(start, visitor);
        }
    }

    public void close() throws IOException {
        if (this.rootStream != null) {
            this.rootStream.close();
        }
    }

    // ---------------------------------------------------------------- anchored

    private byte[] readAnchored(Path target, long maxBytes) throws IOException {
        AnchoredParent parent = openParent(target, false);
        try {
            if (parent.name == null) {
                throw new IOException("target is a directory");
            }
            BasicFileAttributes attributes = attributes(parent);
            if (!attributes.isRegularFile()) {
                throw new IOException("target is not a regular file");
            }
            Set<OpenOption> options = new HashSet<OpenOption>();
            options.add(StandardOpenOption.READ);
            options.add(LinkOption.NOFOLLOW_LINKS);
            SeekableByteChannel channel = parent.stream.newByteChannel(parent.name, options);
            try {
                return readBounded(channel, maxBytes);
            } finally {
                channel.close();
            }
        } finally {
            parent.close();
        }
    }

    private void writeAnchored(Path target, byte[] content) throws IOException {
        AnchoredParent parent = openParent(target, true);
        try {
            if (parent.name == null) {
                throw new IOException("target is a directory");
            }
            BasicFileAttributes existing = attributesOrNull(parent);
            if (existing != null && existing.isDirectory()) {
                throw new IOException("target is a directory");
            }
            if (existing != null && existing.isSymbolicLink()) {
                throw new IOException("target is a symbolic link");
            }
            Path temporary = temporaryName();
            Set<OpenOption> options = new HashSet<OpenOption>();
            options.add(StandardOpenOption.CREATE_NEW);
            options.add(StandardOpenOption.WRITE);
            options.add(LinkOption.NOFOLLOW_LINKS);
            try {
                SeekableByteChannel channel = parent.stream.newByteChannel(temporary, options);
                try {
                    writeAll(channel, content);
                } finally {
                    channel.close();
                }
                moveReplacing(parent.stream, temporary, parent.stream, parent.name);
            } finally {
                deleteQuietly(parent.stream, temporary);
            }
        } finally {
            parent.close();
        }
    }

    private void deleteAnchored(Path target) throws IOException {
        AnchoredParent parent = openParent(target, false);
        try {
            if (parent.name == null) {
                throw new IOException("target is not a regular file");
            }
            BasicFileAttributes attributes = attributes(parent);
            if (!attributes.isRegularFile()) {
                throw new IOException("target is not a regular file");
            }
            parent.stream.deleteFile(parent.name);
        } finally {
            parent.close();
        }
    }

    private void moveAnchored(Path source, Path target) throws IOException {
        AnchoredParent sourceParent = openParent(source, false);
        try {
            AnchoredParent targetParent = openParent(target, true);
            try {
                if (sourceParent.name == null || targetParent.name == null) {
                    throw new IOException("target is a directory");
                }
                moveReplacing(sourceParent.stream, sourceParent.name,
                        targetParent.stream, targetParent.name);
            } finally {
                targetParent.close();
            }
        } finally {
            sourceParent.close();
        }
    }

    private List<String> listAnchored(Path directory, int maxEntries) throws IOException {
        AnchoredParent parent = openParent(directory, false);
        SecureDirectoryStream<Path> handle;
        boolean owned;
        if (parent.name == null) {
            handle = parent.stream;
            owned = false;
        } else {
            handle = parent.stream.newDirectoryStream(parent.name, LinkOption.NOFOLLOW_LINKS);
            owned = true;
        }
        try {
            BasicFileAttributes self = readAttributes(handle, null);
            if (self != null && !self.isDirectory()) {
                throw new IOException("target is not a directory");
            }
            List<String> names = new ArrayList<String>();
            for (Path entry : handle) {
                if (names.size() >= maxEntries) {
                    break;
                }
                Path name = entry.getFileName();
                String text = name.toString();
                BasicFileAttributes attributes = readAttributes(handle, name);
                if (attributes != null && attributes.isDirectory() && !attributes.isSymbolicLink()) {
                    text = text + "/";
                }
                names.add(text);
            }
            return names;
        } finally {
            if (owned) {
                handle.close();
            }
            parent.close();
        }
    }

    private void walkAnchored(Path start, WalkVisitor visitor) throws IOException {
        AnchoredParent parent = openParent(start, false);
        SecureDirectoryStream<Path> handle;
        boolean owned;
        if (parent.name == null) {
            handle = parent.stream;
            owned = false;
        } else {
            handle = parent.stream.newDirectoryStream(parent.name, LinkOption.NOFOLLOW_LINKS);
            owned = true;
        }
        try {
            walkDirectory(handle, start, visitor);
        } finally {
            if (owned) {
                handle.close();
            }
            parent.close();
        }
    }

    private boolean walkDirectory(SecureDirectoryStream<Path> directory, Path path,
            WalkVisitor visitor) throws IOException {
        if (!visitor.visitDirectory(path)) {
            return false;
        }
        for (Path entry : directory) {
            Path name = entry.getFileName();
            Path child = path.resolve(name);
            BasicFileAttributes attributes = readAttributes(directory, name);
            if (attributes == null) {
                continue;
            }
            if (attributes.isDirectory() && !attributes.isSymbolicLink()) {
                SecureDirectoryStream<Path> childStream =
                        directory.newDirectoryStream(name, LinkOption.NOFOLLOW_LINKS);
                try {
                    if (!walkDirectory(childStream, child, visitor)) {
                        return false;
                    }
                } finally {
                    childStream.close();
                }
            } else {
                if (!visitor.visitFile(child, attributes)) {
                    return false;
                }
            }
        }
        return true;
    }

    private AnchoredParent openParent(Path target, boolean createDirectories) throws IOException {
        if (!target.startsWith(this.root)) {
            throw new IOException("path escapes the workspace");
        }
        Path relative = this.root.relativize(target);
        // why: an empty path still reports one name on Unix, so compare its text too.
        if (relative.getNameCount() == 0 || relative.toString().isEmpty()) {
            return new AnchoredParent(this.rootStream, false, null);
        }
        SecureDirectoryStream<Path> current = this.rootStream;
        boolean owned = false;
        Path absolute = this.root;
        for (int index = 0; index < relative.getNameCount() - 1; index++) {
            Path component = relative.getName(index);
            absolute = absolute.resolve(component);
            SecureDirectoryStream<Path> next = null;
            try {
                next = current.newDirectoryStream(component, LinkOption.NOFOLLOW_LINKS);
            } catch (NoSuchFileException error) {
                if (!createDirectories) {
                    if (owned) {
                        current.close();
                    }
                    throw error;
                }
                // why: SecureDirectoryStream has no mkdir; create on the checked
                // absolute path, then re-open through the anchored handle to verify.
                try {
                    Files.createDirectory(absolute);
                    next = current.newDirectoryStream(component, LinkOption.NOFOLLOW_LINKS);
                } catch (IOException failure) {
                    if (owned) {
                        current.close();
                    }
                    throw failure;
                }
            } catch (IOException error) {
                if (owned) {
                    current.close();
                }
                throw error;
            }
            if (owned) {
                current.close();
            }
            current = next;
            owned = true;
        }
        return new AnchoredParent(current, owned, relative.getFileName());
    }

    private BasicFileAttributes attributes(Path target) throws IOException {
        if (this.rootStream != null) {
            AnchoredParent parent = openParent(target, false);
            try {
                if (parent.name == null) {
                    return readAttributes(parent.stream, null);
                }
                BasicFileAttributes attributes = readAttributes(parent.stream, parent.name);
                if (attributes == null) {
                    throw new NoSuchFileException(target.toString());
                }
                return attributes;
            } finally {
                parent.close();
            }
        }
        requireInside(target);
        verifyParents(target);
        return Files.readAttributes(target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    private BasicFileAttributes attributes(AnchoredParent parent) throws IOException {
        if (parent.name == null) {
            return readAttributes(parent.stream, null);
        }
        BasicFileAttributes attributes = readAttributes(parent.stream, parent.name);
        if (attributes == null) {
            throw new NoSuchFileException(parent.name.toString());
        }
        return attributes;
    }

    private BasicFileAttributes attributesOrNull(AnchoredParent parent) {
        try {
            return attributes(parent);
        } catch (IOException error) {
            return null; // why: unreadable attributes are treated as absent
        }
    }

    private static BasicFileAttributes readAttributes(SecureDirectoryStream<Path> directory, Path name) {
        try {
            BasicFileAttributeView view = name == null
                    ? directory.getFileAttributeView(BasicFileAttributeView.class)
                    : directory.getFileAttributeView(name, BasicFileAttributeView.class,
                            LinkOption.NOFOLLOW_LINKS);
            if (view == null) {
                return null; // why: the file has no attribute view
            }
            return view.readAttributes();
        } catch (IOException error) {
            return null; // why: unreadable attributes are treated as absent
        }
    }

    private static void moveReplacing(SecureDirectoryStream<Path> sourceDirectory, Path source,
            SecureDirectoryStream<Path> targetDirectory, Path target) throws IOException {
        try {
            sourceDirectory.move(source, targetDirectory, target);
        } catch (FileAlreadyExistsException error) {
            targetDirectory.deleteFile(target);
            sourceDirectory.move(source, targetDirectory, target);
        }
    }

    private static void deleteQuietly(SecureDirectoryStream<Path> directory, Path name) {
        try {
            directory.deleteFile(name);
        } catch (IOException ignored) {
            // why: cleanup after a failed write is best effort
        }
    }

    // ---------------------------------------------------------------- fallback

    private byte[] readFallback(Path target, long maxBytes) throws IOException {
        requireInside(target);
        verifyParents(target);
        BasicFileAttributes attributes =
                Files.readAttributes(target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile()) {
            throw new IOException("target is not a regular file");
        }
        SeekableByteChannel channel =
                Files.newByteChannel(target, readOptions());
        byte[] data;
        try {
            data = readBounded(channel, maxBytes);
        } finally {
            channel.close();
        }
        // why: discard data if a link was swapped in while the read was running.
        requireInside(target);
        return data;
    }

    private void writeFallback(Path target, byte[] content) throws IOException {
        requireInside(target);
        ensureParentDirectories(target);
        BasicFileAttributes existing = null;
        try {
            existing = Files.readAttributes(target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException error) {
            existing = null;
        }
        if (existing != null && existing.isDirectory()) {
            throw new IOException("target is a directory");
        }
        if (existing != null && existing.isSymbolicLink()) {
            throw new IOException("target is a symbolic link");
        }
        Path parent = target.getParent();
        if (parent == null) {
            throw new IOException("target has no parent directory");
        }
        Path temporary = Files.createTempFile(parent, ".tetherolide-", ".tmp");
        try {
            Files.write(temporary, content, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING);
            requireInside(target);
            verifyParents(target);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException error) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void deleteFallback(Path target) throws IOException {
        requireInside(target);
        verifyParents(target);
        BasicFileAttributes attributes =
                Files.readAttributes(target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile()) {
            throw new IOException("target is not a regular file");
        }
        Files.delete(target);
    }

    private void moveFallback(Path source, Path target) throws IOException {
        requireInside(source);
        requireInside(target);
        verifyParents(source);
        ensureParentDirectories(target);
        BasicFileAttributes existing = null;
        try {
            existing = Files.readAttributes(target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException error) {
            existing = null;
        }
        if (existing != null && existing.isDirectory()) {
            throw new IOException("target is a directory");
        }
        if (existing != null && existing.isSymbolicLink()) {
            throw new IOException("target is a symbolic link");
        }
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private List<String> listFallback(Path directory, int maxEntries) throws IOException {
        requireInside(directory);
        verifyParents(directory);
        BasicFileAttributes self =
                Files.readAttributes(directory, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!self.isDirectory()) {
            throw new IOException("target is not a directory");
        }
        List<String> names = new ArrayList<String>();
        DirectoryStream<Path> entries = Files.newDirectoryStream(directory);
        try {
            for (Path entry : entries) {
                if (names.size() >= maxEntries) {
                    break;
                }
                String text = entry.getFileName().toString();
                try {
                    BasicFileAttributes attributes = Files.readAttributes(entry,
                            BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (attributes.isDirectory() && !attributes.isSymbolicLink()) {
                        text = text + "/";
                    }
                } catch (IOException error) {
                    // why: an entry that vanishes mid-listing is listed by name only
                }
                names.add(text);
            }
        } finally {
            entries.close();
        }
        return names;
    }

    private void walkFallbackChecked(Path start, WalkVisitor visitor) throws IOException {
        requireInside(start);
        verifyParents(start);
        BasicFileAttributes attributes =
                Files.readAttributes(start, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isDirectory()) {
            throw new IOException("target is not a directory");
        }
        walkFallback(start, visitor);
    }

    private boolean walkFallback(Path directory, WalkVisitor visitor) throws IOException {
        if (!visitor.visitDirectory(directory)) {
            return false;
        }
        DirectoryStream<Path> entries = Files.newDirectoryStream(directory);
        try {
            for (Path entry : entries) {
                BasicFileAttributes attributes;
                try {
                    attributes = Files.readAttributes(entry, BasicFileAttributes.class,
                            LinkOption.NOFOLLOW_LINKS);
                } catch (IOException error) {
                    continue;
                }
                if (attributes.isDirectory() && !attributes.isSymbolicLink()) {
                    requireInside(entry);
                    verifyParents(entry);
                    if (!walkFallback(entry, visitor)) {
                        return false;
                    }
                } else {
                    if (!visitor.visitFile(entry, attributes)) {
                        return false;
                    }
                }
            }
        } finally {
            entries.close();
        }
        return true;
    }

    private void requireInside(Path target) throws IOException {
        Path checked = PathGuard.resolveWithin(this.workspace, target.toString());
        if (checked == null || !checked.equals(target) || !target.startsWith(this.root)) {
            throw new IOException("path escapes the workspace");
        }
    }

    private void verifyParents(Path target) throws IOException {
        if (!target.startsWith(this.root)) {
            throw new IOException("path escapes the workspace");
        }
        Path relative = this.root.relativize(target);
        Path current = this.root;
        for (int index = 0; index < relative.getNameCount() - 1; index++) {
            current = current.resolve(relative.getName(index));
            BasicFileAttributes attributes = Files.readAttributes(current,
                    BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isDirectory() || attributes.isSymbolicLink()) {
                throw new IOException("path component is not a plain directory: " + current);
            }
        }
    }

    private void ensureParentDirectories(Path target) throws IOException {
        Path parent = target.getParent();
        if (parent == null) {
            return;
        }
        if (!parent.startsWith(this.root)) {
            throw new IOException("path escapes the workspace");
        }
        Path relative = this.root.relativize(parent);
        Path current = this.root;
        for (int index = 0; index < relative.getNameCount(); index++) {
            Path next = current.resolve(relative.getName(index));
            if (!Files.exists(next, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectory(next);
            }
            BasicFileAttributes attributes = Files.readAttributes(next,
                    BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isDirectory() || attributes.isSymbolicLink()) {
                throw new IOException("path component is not a plain directory: " + next);
            }
            current = next;
        }
    }

    // ------------------------------------------------------------------ shared

    private static Set<OpenOption> readOptions() {
        Set<OpenOption> options = new HashSet<OpenOption>();
        options.add(StandardOpenOption.READ);
        options.add(LinkOption.NOFOLLOW_LINKS);
        return options;
    }

    private static byte[] readBounded(SeekableByteChannel channel, long maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteBuffer buffer = ByteBuffer.allocate(BUFFER_SIZE);
        long total = 0;
        while (true) {
            int read = channel.read(buffer);
            if (read < 0) {
                break;
            }
            total = total + read;
            if (total > maxBytes) {
                throw new IOException("file exceeds the " + maxBytes + " byte read limit");
            }
            output.write(buffer.array(), 0, read);
            buffer.clear();
        }
        return output.toByteArray();
    }

    private static void writeAll(SeekableByteChannel channel, byte[] content) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(content);
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
    }

    private static Path temporaryName() {
        return java.nio.file.Paths.get(".tetherolide-" + UUID.randomUUID().toString() + ".tmp");
    }

    private static final class AnchoredParent implements Closeable {

        private final SecureDirectoryStream<Path> stream;
        private final boolean owned;
        private final Path name;

        private AnchoredParent(SecureDirectoryStream<Path> streamValue, boolean ownedValue, Path nameValue) {
            this.stream = streamValue;
            this.owned = ownedValue;
            this.name = nameValue;
        }

        public void close() throws IOException {
            if (this.owned) {
                this.stream.close();
            }
        }
    }
}
