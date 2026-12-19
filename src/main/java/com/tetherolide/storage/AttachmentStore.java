package com.tetherolide.storage;

import com.tetherolide.domain.Attachment;
import com.tetherolide.policy.PathGuard;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Content-addressed attachment files with streaming hashes and deduplication. */
public final class AttachmentStore {

    private static final int BUFFER_BYTES = 65536;
    private static final long TEMP_LIFETIME_MS = 3600000L;
    private static final long UNREFERENCED_GRACE_MS = 86400000L;

    private final Path attachmentsRoot;
    private final Database database;

    public AttachmentStore(Path attachmentsRoot, Database database) {
        if (attachmentsRoot == null) {
            throw new IllegalArgumentException("Attachments root is required");
        }
        this.attachmentsRoot = attachmentsRoot.toAbsolutePath().normalize();
        this.database = database;
    }

    /** Streams a source file into content-addressed storage and records its metadata. */
    public Attachment store(Path source, String fileName, String mediaType) throws IOException {
        createAttachmentsRoot();
        Path temporary = Files.createTempFile(this.attachmentsRoot, "upload-", ".tmp");
        MessageDigest digest = sha256OrDelete(temporary);
        long size = copyAndDigest(source, temporary, digest);
        byte[] hash = digest.digest();
        String hex = HexFormat.of().formatHex(hash);
        String storageKey = hex.substring(0, 2) + "/" + hex.substring(2);
        Path target = this.attachmentsRoot.resolve(storageKey);
        Attachment attachment = describe(hex, size, mediaType, storageKey, fileName);
        return persist(attachment, hash, temporary, target);
    }

    private void createAttachmentsRoot() throws IOException {
        try {
            Files.createDirectories(this.attachmentsRoot);
        } catch (IOException error) {
            throw new IOException("Could not create attachments directory: " + this.attachmentsRoot, error);
        }
    }

    private MessageDigest sha256OrDelete(Path temporary) throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception error) {
            Files.deleteIfExists(temporary);
            throw new IOException("SHA-256 is unavailable", error);
        }
    }

    private long copyAndDigest(Path source, Path temporary, MessageDigest digest) throws IOException {
        long size = 0;
        InputStream input = Files.newInputStream(source);
        OutputStream output = Files.newOutputStream(temporary);
        try {
            byte[] buffer = new byte[BUFFER_BYTES];
            int count = input.read(buffer);
            while (count != -1) {
                digest.update(buffer, 0, count);
                output.write(buffer, 0, count);
                size += count;
                count = input.read(buffer);
            }
        } finally {
            input.close();
            output.close();
        }
        return size;
    }

    private Attachment describe(String hex, long size, String mediaType, String storageKey,
            String fileName) {
        Attachment attachment = new Attachment();
        attachment.setSha256(hex);
        attachment.setSizeBytes(size);
        attachment.setMediaType(mediaType == null ? "application/octet-stream" : mediaType);
        attachment.setStorageKey(storageKey);
        attachment.setFileName(fileName == null ? "" : fileName);
        return attachment;
    }

    private Attachment persist(Attachment attachment, byte[] hash, Path temporary, Path target)
            throws IOException {
        // Why: the writer lock covers the duplicate check, the file move, and the row
        // insert so garbage collection can never delete a file this store just wrote.
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            Attachment duplicate = this.findByHash(transaction.connection(), hash);
            if (duplicate != null) {
                Files.deleteIfExists(temporary);
                transaction.commit();
                return duplicate;
            }
            moveIntoPlace(temporary, target);
            insertRow(transaction.connection(), attachment, hash);
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IOException("Could not record attachment metadata", error);
        } catch (IOException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw error;
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
        return attachment;
    }

    private void moveIntoPlace(Path temporary, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException error) {
            // Some file systems cannot atomically move across directories.
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void insertRow(Connection connection, Attachment attachment, byte[] hash)
            throws SQLException {
        PreparedStatement statement = JdbcSupport.prepare(connection,
                "INSERT INTO attachments (id, sha256, size_bytes, media_type, storage_key, "
                + "file_name, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)");
        try {
            statement.setBytes(1, StorageIds.toBytes(attachment.getId()));
            statement.setBytes(2, hash);
            statement.setLong(3, attachment.getSizeBytes());
            statement.setString(4, attachment.getMediaType());
            statement.setString(5, attachment.getStorageKey());
            statement.setString(6, attachment.getFileName());
            statement.setLong(7, attachment.getCreatedAt());
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    public Path open(UUID id) {
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT storage_key FROM attachments WHERE id = ?");
            try {
                statement.setBytes(1, StorageIds.toBytes(id));
                ResultSet result = statement.executeQuery();
                if (result.next()) {
                    // Why: the key comes from the database, which may have been tampered with.
                    return PathGuard.resolveWithin(this.attachmentsRoot, result.getString(1));
                }
            } finally {
                statement.close();
            }
            return null; // why: no row means no attachment
        } catch (SQLException error) {
            throw new IllegalStateException("Could not open attachment " + id, error);
        } finally {
            this.closeQuietly(connection);
        }
    }

    public List<Attachment> list() {
        ArrayList<Attachment> attachments = new ArrayList<Attachment>();
        Connection connection = null;
        try {
            connection = this.database.connection();
            PreparedStatement statement = JdbcSupport.prepare(connection,
                    "SELECT id, sha256, size_bytes, media_type, storage_key, file_name, created_at "
                    + "FROM attachments ORDER BY created_at DESC, id");
            try {
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    attachments.add(this.readAttachment(result));
                }
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Could not list attachments", error);
        } finally {
            this.closeQuietly(connection);
        }
        return attachments;
    }

    /** Links an attachment to a message so garbage collection can keep it. */
    public void addReference(UUID messageId, UUID attachmentId) {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "MERGE INTO message_attachments (message_id, attachment_id) "
                    + "KEY(message_id, attachment_id) VALUES (?, ?)");
            try {
                statement.setBytes(1, StorageIds.toBytes(messageId));
                statement.setBytes(2, StorageIds.toBytes(attachmentId));
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not link attachment " + attachmentId, error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    /** Removes orphaned files and old records that no message references. */
    public void deleteUnreferenced() {
        // Why: rows and files must be collected under one writer lock. Otherwise a
        // concurrent store can insert a row after the keep-set snapshot and its file
        // would still be deleted.
        this.database.lockWriter();
        try {
            this.deleteUnreferencedRows();
            this.deleteUnreferencedFiles();
        } finally {
            this.database.unlockWriter();
        }
    }

    private void deleteUnreferencedRows() {
        WriteTransaction transaction = null;
        try {
            transaction = new WriteTransaction(this.database);
            PreparedStatement statement = JdbcSupport.prepare(transaction.connection(),
                    "DELETE FROM attachments WHERE id IN (SELECT a.id FROM attachments a "
                    + "WHERE a.created_at < ? AND NOT EXISTS "
                    + "(SELECT 1 FROM message_attachments ma WHERE ma.attachment_id = a.id))");
            try {
                statement.setLong(1, System.currentTimeMillis() - UNREFERENCED_GRACE_MS);
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            transaction.commit();
        } catch (SQLException error) {
            if (transaction != null) {
                transaction.rollback();
            }
            throw new IllegalStateException("Could not remove unreferenced attachments", error);
        } finally {
            if (transaction != null) {
                transaction.close();
            }
        }
    }

    private void deleteUnreferencedFiles() {
        HashSet<String> known = new HashSet<String>();
        List<Attachment> attachments = this.list();
        for (int index = 0; index < attachments.size(); index++) {
            known.add(attachments.get(index).getStorageKey());
        }
        ArrayList<File> files = new ArrayList<File>();
        this.collectFiles(this.attachmentsRoot.toFile(), files);
        long now = System.currentTimeMillis();
        for (int index = 0; index < files.size(); index++) {
            File file = files.get(index);
            String key = this.attachmentsRoot.relativize(file.toPath()).toString().replace('\\', '/');
            if (key.startsWith("upload-") && key.endsWith(".tmp")) {
                if (now - file.lastModified() > TEMP_LIFETIME_MS) {
                    file.delete();
                }
            } else if (!known.contains(key)) {
                file.delete();
            }
        }
    }

    /** Computes a SHA-256 digest without loading the whole file into memory. */
    public byte[] hash(Path path) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (Exception error) {
            throw new IOException("SHA-256 is unavailable", error);
        }
        InputStream input = Files.newInputStream(path);
        try {
            byte[] buffer = new byte[BUFFER_BYTES];
            int count = input.read(buffer);
            while (count != -1) {
                digest.update(buffer, 0, count);
                count = input.read(buffer);
            }
        } finally {
            input.close();
        }
        return digest.digest();
    }

    private Attachment findByHash(Connection connection, byte[] hash) throws SQLException {
        PreparedStatement statement = JdbcSupport.prepare(connection,
                "SELECT id, sha256, size_bytes, media_type, storage_key, file_name, created_at "
                + "FROM attachments WHERE sha256 = ?");
        try {
            statement.setBytes(1, hash);
            ResultSet result = statement.executeQuery();
            if (result.next()) {
                return this.readAttachment(result);
            }
            return null; // why: no row means no attachment
        } finally {
            statement.close();
        }
    }

    private Attachment readAttachment(ResultSet result) throws SQLException {
        Attachment attachment = new Attachment();
        attachment.setId(StorageIds.fromBytes(result.getBytes("id")));
        attachment.setSha256(HexFormat.of().formatHex(result.getBytes("sha256")));
        attachment.setSizeBytes(result.getLong("size_bytes"));
        attachment.setMediaType(result.getString("media_type"));
        attachment.setStorageKey(result.getString("storage_key"));
        attachment.setFileName(result.getString("file_name"));
        attachment.setCreatedAt(result.getLong("created_at"));
        return attachment;
    }

    private void collectFiles(File directory, List<File> files) {
        File[] entries = directory.listFiles();
        if (entries == null) {
            return;
        }
        for (int index = 0; index < entries.length; index++) {
            File entry = entries[index];
            // Why: following a link could hash or delete files outside the attachments root.
            if (Files.isSymbolicLink(entry.toPath())) {
                continue;
            }
            if (entry.isDirectory()) {
                this.collectFiles(entry, files);
            } else {
                files.add(entry);
            }
        }
    }

    private void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // A failed close must not hide the original repository error.
            }
        }
    }
}
