package com.tetherolide.conversation.advanced;

import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

/** Updates conversation lifecycle flags and titles in one transaction each. */
public final class ConversationFlags {

    private static final String PIN_SQL =
            "UPDATE conversations SET pinned = ?, updated_at = ? WHERE id = ?";
    private static final String ARCHIVE_SQL =
            "UPDATE conversations SET archived = ?, updated_at = ? WHERE id = ?";
    private static final String RENAME_SQL =
            "UPDATE conversations SET title = ?, updated_at = ? WHERE id = ?";

    private final Database database;

    public ConversationFlags(Database database) {
        if (database == null) {
            throw new IllegalArgumentException("Database is required");
        }
        this.database = database;
    }

    public boolean pin(UUID conversationId) {
        return this.setFlag(conversationId, PIN_SQL, true);
    }

    public boolean unpin(UUID conversationId) {
        return this.setFlag(conversationId, PIN_SQL, false);
    }

    public boolean archive(UUID conversationId) {
        return this.setFlag(conversationId, ARCHIVE_SQL, true);
    }

    public boolean unarchive(UUID conversationId) {
        return this.setFlag(conversationId, ARCHIVE_SQL, false);
    }

    /** Renames a conversation; blank titles are rejected. */
    public boolean rename(UUID conversationId, String title) {
        if (conversationId == null) {
            throw new IllegalArgumentException("Conversation id is required");
        }
        if (title == null || title.trim().length() == 0) {
            throw new IllegalArgumentException("Title is required");
        }
        return this.update(conversationId, RENAME_SQL, false, title);
    }

    private boolean setFlag(UUID conversationId, String sql, boolean value) {
        if (conversationId == null) {
            throw new IllegalArgumentException("Conversation id is required");
        }
        return this.update(conversationId, sql, value, null);
    }

    private boolean update(UUID conversationId, String sql, boolean flagValue, String title) {
        Connection connection = null;
        ConversationRepository.acquireWriterLock(this.database);
        try {
            connection = this.database.connection();
            connection.setAutoCommit(false);
            PreparedStatement statement = AdvancedJdbc.prepare(connection, sql);
            try {
                if (title == null) {
                    statement.setBoolean(1, flagValue);
                } else {
                    statement.setString(1, title);
                }
                statement.setLong(2, System.currentTimeMillis());
                statement.setBytes(3, AdvancedIds.toBytes(conversationId));
                int updated = statement.executeUpdate();
                connection.commit();
                return updated > 0;
            } finally {
                statement.close();
            }
        } catch (SQLException error) {
            AdvancedJdbc.rollbackQuietly(connection);
            throw new IllegalStateException("Could not update conversation " + conversationId, error);
        } finally {
            AdvancedJdbc.closeQuietly(connection);
            ConversationRepository.releaseWriterLock(this.database);
        }
    }
}
