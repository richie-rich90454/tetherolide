package com.tetherolide.conversation.advanced;

import com.tetherolide.domain.Ids;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Copies a conversation prefix into a new conversation with remapped message links. */
public final class ConversationBrancher {

    private final Database database;

    public ConversationBrancher(Database database) {
        if (database == null) {
            throw new IllegalArgumentException("Database is required");
        }
        this.database = database;
    }

    /** Branches the history through fromMessageId and returns the new conversation id. */
    public UUID branch(UUID conversationId, UUID fromMessageId, String title) {
        if (conversationId == null) {
            throw new IllegalArgumentException("Conversation id is required");
        }
        if (fromMessageId == null) {
            throw new IllegalArgumentException("Source message id is required");
        }
        Connection connection = null;
        ConversationRepository.acquireWriterLock(this.database);
        try {
            connection = this.database.connection();
            connection.setAutoCommit(false);
            Map<String, String> source = ConversationRows.conversation(connection, conversationId);
            if (source == null) {
                throw new IllegalArgumentException("Conversation not found: " + conversationId);
            }
            List<Map<String, String>> messages = ConversationRows.messages(connection, conversationId);
            int endIndex = this.indexOf(messages, fromMessageId);
            if (endIndex < 0) {
                throw new IllegalArgumentException("Message is not in conversation: " + fromMessageId);
            }

            UUID branchId = Ids.newId();
            String branchTitle = title;
            if (branchTitle == null || branchTitle.trim().length() == 0) {
                branchTitle = "Branch of " + this.text(source.get("title"));
            }
            this.insertConversation(connection, branchId, source, branchTitle, fromMessageId);
            this.insertPrefix(connection, branchId, messages, endIndex);
            connection.commit();
            return branchId;
        } catch (SQLException error) {
            AdvancedJdbc.rollbackQuietly(connection);
            throw new IllegalStateException("Could not branch conversation " + conversationId, error);
        } catch (IOException error) {
            AdvancedJdbc.rollbackQuietly(connection);
            throw new IllegalStateException("Could not encode branch metadata", error);
        } finally {
            AdvancedJdbc.closeQuietly(connection);
            ConversationRepository.releaseWriterLock(this.database);
        }
    }

    private int indexOf(List<Map<String, String>> messages, UUID messageId) {
        for (int index = 0; index < messages.size(); index++) {
            String candidate = this.text(messages.get(index).get("id"));
            if (messageId.toString().equals(candidate)) {
                return index;
            }
        }
        return -1;
    }

    private void insertConversation(Connection connection, UUID branchId, Map<String, String> source,
            String title, UUID fromMessageId) throws SQLException, IOException {
        LinkedHashMap<String, String> metadata = new LinkedHashMap<String, String>();
        metadata.put("branchedFrom", this.text(source.get("id")));
        metadata.put("branchMessageId", Ids.text(fromMessageId));
        String metadataJson = AdvancedJson.stringify(metadata);
        PreparedStatement statement = AdvancedJdbc.prepare(connection,
                "INSERT INTO conversations (id, mode, title, created_at, updated_at, pinned, "
                + "archived, metadata_json) VALUES (?, ?, ?, ?, ?, ?, ?, ?)");
        try {
            long now = System.currentTimeMillis();
            statement.setBytes(1, AdvancedIds.toBytes(branchId));
            statement.setString(2, this.text(source.get("mode")));
            statement.setString(3, title);
            statement.setLong(4, now);
            statement.setLong(5, now);
            statement.setBoolean(6, false);
            statement.setBoolean(7, false);
            statement.setString(8, metadataJson);
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    private void insertPrefix(Connection connection, UUID branchId,
            List<Map<String, String>> messages, int endIndex) throws SQLException {
        HashMap<UUID, UUID> newIds = new HashMap<UUID, UUID>();
        for (int index = 0; index <= endIndex; index++) {
            Map<String, String> fields = messages.get(index);
            UUID messageId = Ids.newId();
            UUID sourceId = Ids.parse(this.text(fields.get("id")));
            if (sourceId != null) {
                newIds.put(sourceId, messageId);
            }
            UUID sourceParent = Ids.parse(this.text(fields.get("parentMessageId")));
            UUID parentId = null;
            if (sourceParent != null) {
                parentId = newIds.get(sourceParent);
            }
            long createdAt = this.parseLong(fields.get("createdAt"), System.currentTimeMillis());
            PreparedStatement statement = AdvancedJdbc.prepare(connection,
                    "INSERT INTO messages (id, conversation_id, sequence_no, parent_message_id, "
                    + "role, text, content_version, content_json, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, AdvancedIds.toBytes(messageId));
                statement.setBytes(2, AdvancedIds.toBytes(branchId));
                statement.setLong(3, index + 1L);
                statement.setBytes(4, AdvancedIds.toBytes(parentId));
                statement.setString(5, this.text(fields.get("role")));
                statement.setString(6, this.text(fields.get("text")));
                statement.setInt(7, (int) this.parseLong(fields.get("contentVersion"), 1L));
                statement.setString(8, this.text(fields.get("contentJson")));
                statement.setLong(9, createdAt);
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            ConversationIndexer.index(connection, messageId, branchId,
                this.text(fields.get("text")), createdAt);
            this.copyParts(connection, sourceId, messageId);
            this.copyAttachments(connection, sourceId, messageId);
        }
    }

    /** Copies typed parts so a branch keeps the full message shape, not only text. */
    private void copyParts(Connection connection, UUID sourceMessageId, UUID targetMessageId)
            throws SQLException {
        if (sourceMessageId == null) {
            return;
        }
        ArrayList<String> partTypes = new ArrayList<String>();
        ArrayList<String> payloads = new ArrayList<String>();
        ArrayList<Integer> indexes = new ArrayList<Integer>();
        PreparedStatement read = AdvancedJdbc.prepare(connection,
                "SELECT part_index, part_type, payload_json FROM message_parts "
                + "WHERE message_id = ? ORDER BY part_index");
        try {
            read.setBytes(1, AdvancedIds.toBytes(sourceMessageId));
            ResultSet result = read.executeQuery();
            while (result.next()) {
                indexes.add(Integer.valueOf(result.getInt(1)));
                partTypes.add(result.getString(2));
                payloads.add(result.getString(3));
            }
        } finally {
            read.close();
        }
        PreparedStatement write = AdvancedJdbc.prepare(connection,
                "INSERT INTO message_parts (id, message_id, part_index, part_type, payload_json) "
                + "VALUES (?, ?, ?, ?, ?)");
        try {
            for (int index = 0; index < indexes.size(); index++) {
                write.setBytes(1, AdvancedIds.toBytes(Ids.newId()));
                write.setBytes(2, AdvancedIds.toBytes(targetMessageId));
                write.setInt(3, indexes.get(index).intValue());
                write.setString(4, partTypes.get(index));
                write.setString(5, payloads.get(index));
                write.executeUpdate();
            }
        } finally {
            write.close();
        }
    }

    /** Relinks the same content-addressed attachments to the branched message. */
    private void copyAttachments(Connection connection, UUID sourceMessageId, UUID targetMessageId)
            throws SQLException {
        if (sourceMessageId == null) {
            return;
        }
        ArrayList<UUID> attachmentIds = new ArrayList<UUID>();
        PreparedStatement read = AdvancedJdbc.prepare(connection,
                "SELECT attachment_id FROM message_attachments WHERE message_id = ?");
        try {
            read.setBytes(1, AdvancedIds.toBytes(sourceMessageId));
            ResultSet result = read.executeQuery();
            while (result.next()) {
                attachmentIds.add(AdvancedIds.fromBytes(result.getBytes(1)));
            }
        } finally {
            read.close();
        }
        PreparedStatement write = AdvancedJdbc.prepare(connection,
                "MERGE INTO message_attachments (message_id, attachment_id) "
                + "KEY(message_id, attachment_id) VALUES (?, ?)");
        try {
            for (int index = 0; index < attachmentIds.size(); index++) {
                write.setBytes(1, AdvancedIds.toBytes(targetMessageId));
                write.setBytes(2, AdvancedIds.toBytes(attachmentIds.get(index)));
                write.executeUpdate();
            }
        } finally {
            write.close();
        }
    }

    private String text(String value) {
        if (value == null) {
            return "";
        }
        return value;
    }

    private long parseLong(String value, long fallback) {
        if (value == null || value.length() == 0) {
            return fallback;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException error) {
            return fallback;
        }
    }
}
