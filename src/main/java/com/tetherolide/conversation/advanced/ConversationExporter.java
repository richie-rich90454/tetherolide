package com.tetherolide.conversation.advanced;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.tetherolide.domain.Ids;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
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

/** Exports and imports versioned conversation JSON using the shared database. */
public final class ConversationExporter {

    private static final String FORMAT = "tetherolide-conversation";
    private static final int VERSION = 1;
    private static final char SEPARATOR = (char) 31;
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final JsonFactory FACTORY = new JsonFactory();

    private final Database database;

    public ConversationExporter(Database database) {
        if (database == null) {
            throw new IllegalArgumentException("Database is required");
        }
        this.database = database;
    }

    /** Returns a versioned JSON document with metadata and messages in sequence order. */
    public String export(UUID conversationId) {
        if (conversationId == null) {
            throw new IllegalArgumentException("Conversation id is required");
        }
        Connection connection = null;
        try {
            connection = this.database.connection();
            Map<String, String> conversation = ConversationRows.conversation(connection, conversationId);
            if (conversation == null) {
                throw new IllegalArgumentException("Conversation not found: " + conversationId);
            }
            List<Map<String, String>> messages = ConversationRows.messages(connection, conversationId);
            return this.toJson(connection, conversation, messages);
        } catch (SQLException error) {
            throw new IllegalStateException("Could not export conversation " + conversationId, error);
        } catch (IOException error) {
            throw new IllegalStateException("Could not encode conversation " + conversationId, error);
        } finally {
            AdvancedJdbc.closeQuietly(connection);
        }
    }

    /** Recreates an export with fresh message ids; importing the same document twice is a no-op. */
    public UUID importConversation(String json) {
        if (json == null || json.trim().length() == 0) {
            throw new IllegalArgumentException("Export JSON is required");
        }
        try {
            Map<String, String> root = AdvancedJson.object(json);
            if (!FORMAT.equals(root.get("format"))
                    || !Integer.toString(VERSION).equals(root.get("version"))) {
                throw new IllegalArgumentException("Unsupported conversation export format");
            }
            Map<String, String> conversation = AdvancedJson.object(root.get("conversation"));
            List<String> rawMessages = AdvancedJson.elements(root.get("messages"));
            ArrayList<Map<String, String>> messages = new ArrayList<Map<String, String>>();
            for (int index = 0; index < rawMessages.size(); index++) {
                messages.add(AdvancedJson.object(rawMessages.get(index)));
            }

            byte[] hash = this.sourceHash(conversation, messages);
            UUID importedId = this.idFromHash(hash);
            LinkedHashMap<String, String> metadata = new LinkedHashMap<String, String>();
            metadata.put("sourceHash", this.hex(hash));
            metadata.put("sourceConversationId", this.text(conversation.get("id")));
            String metadataJson = AdvancedJson.stringify(metadata);

            Connection connection = null;
            ConversationRepository.acquireWriterLock(this.database);
            try {
                connection = this.database.connection();
                connection.setAutoCommit(false);
                if (!this.exists(connection, importedId)) {
                    // Why: the id comes from the source hash, so a repeat import is an indexed no-op.
                    this.insertConversation(connection, importedId, conversation, metadataJson);
                    this.insertMessages(connection, importedId, messages);
                }
                this.attachCollection(connection, importedId, conversation.get("collection"));
                connection.commit();
                return importedId;
            } catch (SQLException error) {
                AdvancedJdbc.rollbackQuietly(connection);
                throw new IllegalStateException("Could not import conversation", error);
            } finally {
                AdvancedJdbc.closeQuietly(connection);
                ConversationRepository.releaseWriterLock(this.database);
            }
        } catch (IOException error) {
            throw new IllegalArgumentException("Invalid conversation export JSON", error);
        }
    }

    private String toJson(Connection connection, Map<String, String> conversation,
            List<Map<String, String>> messages) throws IOException, SQLException {
        StringWriter output = new StringWriter();
        JsonGenerator generator = FACTORY.createGenerator(output);
        try {
            generator.writeStartObject();
            generator.writeStringField("format", FORMAT);
            generator.writeNumberField("version", VERSION);
            generator.writeFieldName("conversation");
            this.writeConversation(generator, conversation);
            generator.writeArrayFieldStart("messages");
            for (int index = 0; index < messages.size(); index++) {
                this.writeMessage(connection, generator, messages.get(index));
            }
            generator.writeEndArray();
            generator.writeEndObject();
            generator.flush();
            return output.toString();
        } finally {
            generator.close();
        }
    }

    private void writeConversation(JsonGenerator generator, Map<String, String> fields)
            throws IOException {
        generator.writeStartObject();
        generator.writeStringField("id", this.text(fields.get("id")));
        generator.writeStringField("mode", this.text(fields.get("mode")));
        generator.writeStringField("title", this.text(fields.get("title")));
        generator.writeNumberField("createdAt", this.parseLong(fields.get("createdAt"), 0L));
        generator.writeNumberField("updatedAt", this.parseLong(fields.get("updatedAt"), 0L));
        generator.writeBooleanField("pinned", this.parseBoolean(fields.get("pinned")));
        generator.writeBooleanField("archived", this.parseBoolean(fields.get("archived")));
        generator.writeStringField("collection", this.text(fields.get("collection")));
        generator.writeStringField("metadataJson", this.text(fields.get("metadataJson")));
        generator.writeEndObject();
    }

    private void writeMessage(Connection connection, JsonGenerator generator,
            Map<String, String> fields) throws IOException, SQLException {
        generator.writeStartObject();
        generator.writeStringField("id", this.text(fields.get("id")));
        generator.writeNumberField("sequenceNo", this.parseLong(fields.get("sequenceNo"), 0L));
        generator.writeStringField("parentMessageId", this.text(fields.get("parentMessageId")));
        generator.writeStringField("role", this.text(fields.get("role")));
        generator.writeStringField("text", this.text(fields.get("text")));
        generator.writeNumberField("contentVersion",
                (int) this.parseLong(fields.get("contentVersion"), 1L));
        generator.writeStringField("contentJson", this.text(fields.get("contentJson")));
        generator.writeNumberField("createdAt", this.parseLong(fields.get("createdAt"), 0L));
        generator.writeStringField("modelId", this.text(fields.get("modelId")));
        generator.writeStringField("providerAccountId", this.text(fields.get("providerAccountId")));
        generator.writeNumberField("promptTokens", this.parseLong(fields.get("promptTokens"), 0L));
        generator.writeNumberField("completionTokens",
                this.parseLong(fields.get("completionTokens"), 0L));
        generator.writeNumberField("cachedTokens", this.parseLong(fields.get("cachedTokens"), 0L));
        generator.writeNumberField("latencyMillis", this.parseLong(fields.get("latencyMillis"), 0L));
        generator.writeStringField("finishReason", this.text(fields.get("finishReason")));
        UUID messageId = Ids.parse(this.text(fields.get("id")));
        this.writeParts(connection, generator, messageId);
        this.writeAttachments(connection, generator, messageId);
        generator.writeEndObject();
    }

    private void writeParts(Connection connection, JsonGenerator generator, UUID messageId)
            throws IOException, SQLException {
        generator.writeArrayFieldStart("parts");
        if (messageId != null) {
            PreparedStatement statement = AdvancedJdbc.prepare(connection,
                    "SELECT part_index, part_type, payload_json FROM message_parts "
                    + "WHERE message_id = ? ORDER BY part_index");
            try {
                statement.setBytes(1, AdvancedIds.toBytes(messageId));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    generator.writeStartObject();
                    generator.writeNumberField("partIndex", result.getInt(1));
                    generator.writeStringField("partType", this.text(result.getString(2)));
                    generator.writeStringField("payloadJson", this.text(result.getString(3)));
                    generator.writeEndObject();
                }
            } finally {
                statement.close();
            }
        }
        generator.writeEndArray();
    }

    private void writeAttachments(Connection connection, JsonGenerator generator, UUID messageId)
            throws IOException, SQLException {
        generator.writeArrayFieldStart("attachments");
        if (messageId != null) {
            PreparedStatement statement = AdvancedJdbc.prepare(connection,
                    "SELECT attachment_id FROM message_attachments WHERE message_id = ? "
                    + "ORDER BY attachment_id");
            try {
                statement.setBytes(1, AdvancedIds.toBytes(messageId));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    generator.writeString(Ids.text(AdvancedIds.fromBytes(result.getBytes(1))));
                }
            } finally {
                statement.close();
            }
        }
        generator.writeEndArray();
    }

    private boolean exists(Connection connection, UUID id) throws SQLException {
        PreparedStatement statement = AdvancedJdbc.prepare(connection,
                "SELECT 1 FROM conversations WHERE id = ?");
        try {
            statement.setBytes(1, AdvancedIds.toBytes(id));
            ResultSet result = statement.executeQuery();
            return result.next();
        } finally {
            statement.close();
        }
    }

    private void insertConversation(Connection connection, UUID id, Map<String, String> fields,
            String metadataJson) throws SQLException {
        PreparedStatement statement = AdvancedJdbc.prepare(connection,
                "INSERT INTO conversations (id, mode, title, created_at, updated_at, pinned, "
                + "archived, metadata_json) VALUES (?, ?, ?, ?, ?, ?, ?, ?)");
        try {
            statement.setBytes(1, AdvancedIds.toBytes(id));
            statement.setString(2, this.text(fields.get("mode")));
            statement.setString(3, this.text(fields.get("title")));
            statement.setLong(4, this.parseLong(fields.get("createdAt"), System.currentTimeMillis()));
            statement.setLong(5, this.parseLong(fields.get("updatedAt"), System.currentTimeMillis()));
            statement.setBoolean(6, this.parseBoolean(fields.get("pinned")));
            statement.setBoolean(7, this.parseBoolean(fields.get("archived")));
            statement.setString(8, metadataJson);
            statement.executeUpdate();
        } finally {
            statement.close();
        }
    }

    private void insertMessages(Connection connection, UUID conversationId,
            List<Map<String, String>> messages) throws SQLException {
        HashMap<UUID, UUID> newIds = new HashMap<UUID, UUID>();
        for (int index = 0; index < messages.size(); index++) {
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
                    + "role, text, content_version, content_json, created_at, model_id, "
                    + "provider_account_id, prompt_tokens, completion_tokens, cached_tokens, "
                    + "latency_millis, finish_reason) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, AdvancedIds.toBytes(messageId));
                statement.setBytes(2, AdvancedIds.toBytes(conversationId));
                statement.setLong(3, index + 1L);
                statement.setBytes(4, AdvancedIds.toBytes(parentId));
                statement.setString(5, this.text(fields.get("role")));
                statement.setString(6, this.text(fields.get("text")));
                statement.setInt(7, (int) this.parseLong(fields.get("contentVersion"), 1L));
                statement.setString(8, this.text(fields.get("contentJson")));
                statement.setLong(9, createdAt);
                statement.setString(10, ConversationRows.bounded(fields.get("modelId"),
                        ConversationRows.MAX_MODEL_ID_CHARS));
                statement.setString(11, ConversationRows.bounded(fields.get("providerAccountId"),
                        ConversationRows.MAX_PROVIDER_ACCOUNT_CHARS));
                statement.setLong(12, this.parseLong(fields.get("promptTokens"), 0L));
                statement.setLong(13, this.parseLong(fields.get("completionTokens"), 0L));
                statement.setLong(14, this.parseLong(fields.get("cachedTokens"), 0L));
                statement.setLong(15, this.parseLong(fields.get("latencyMillis"), 0L));
                statement.setString(16, ConversationRows.bounded(fields.get("finishReason"),
                        ConversationRows.MAX_FINISH_REASON_CHARS));
                statement.executeUpdate();
            } finally {
                statement.close();
            }
            ConversationIndexer.index(connection, messageId, conversationId,
                this.text(fields.get("text")), createdAt);
            this.insertParts(connection, messageId, fields.get("parts"));
            this.insertAttachments(connection, messageId, fields.get("attachments"));
        }
    }

    /** Copies typed message parts; older exports simply have no parts array. */
    private void insertParts(Connection connection, UUID messageId, String partsJson)
            throws SQLException {
        if (partsJson == null || partsJson.length() == 0) {
            return;
        }
        List<String> parts;
        try {
            parts = AdvancedJson.elements(partsJson);
        } catch (IOException error) {
            throw new SQLException("Could not read exported message parts", error);
        }
        PreparedStatement statement = AdvancedJdbc.prepare(connection,
                "INSERT INTO message_parts (id, message_id, part_index, part_type, payload_json) "
                + "VALUES (?, ?, ?, ?, ?)");
        try {
            for (int index = 0; index < parts.size(); index++) {
                Map<String, String> part;
                try {
                    part = AdvancedJson.object(parts.get(index));
                } catch (IOException error) {
                    throw new SQLException("Could not read an exported message part", error);
                }
                statement.setBytes(1, AdvancedIds.toBytes(Ids.newId()));
                statement.setBytes(2, AdvancedIds.toBytes(messageId));
                statement.setInt(3, (int) this.parseLong(part.get("partIndex"), 0L));
                statement.setString(4, this.text(part.get("partType")));
                statement.setString(5, this.text(part.get("payloadJson")));
                statement.executeUpdate();
            }
        } finally {
            statement.close();
        }
    }

    /** Relinks attachment ids that exist in this database; older exports have none. */
    private void insertAttachments(Connection connection, UUID messageId, String attachmentsJson)
            throws SQLException {
        if (attachmentsJson == null || attachmentsJson.length() == 0) {
            return;
        }
        List<String> attachmentIds;
        try {
            attachmentIds = AdvancedJson.elements(attachmentsJson);
        } catch (IOException error) {
            throw new SQLException("Could not read exported message attachments", error);
        }
        PreparedStatement exists = AdvancedJdbc.prepare(connection,
                "SELECT 1 FROM attachments WHERE id = ?");
        PreparedStatement link = AdvancedJdbc.prepare(connection,
                "MERGE INTO message_attachments (message_id, attachment_id) "
                + "KEY(message_id, attachment_id) VALUES (?, ?)");
        try {
            for (int index = 0; index < attachmentIds.size(); index++) {
                UUID attachmentId = Ids.parse(attachmentIds.get(index));
                if (attachmentId == null) {
                    continue;
                }
                exists.setBytes(1, AdvancedIds.toBytes(attachmentId));
                ResultSet result = exists.executeQuery();
                boolean present = result.next();
                result.close();
                if (present) {
                    link.setBytes(1, AdvancedIds.toBytes(messageId));
                    link.setBytes(2, AdvancedIds.toBytes(attachmentId));
                    link.executeUpdate();
                }
            }
        } finally {
            exists.close();
            link.close();
        }
    }

    /** Recreates the exported collection by name, or links to an existing one. */
    private void attachCollection(Connection connection, UUID conversationId, String name)
            throws SQLException {
        String collectionName = name == null ? "" : name.trim();
        if (collectionName.length() == 0) {
            return;
        }
        UUID collectionId = null;
        PreparedStatement find = AdvancedJdbc.prepare(connection,
                "SELECT id FROM conversation_collections WHERE name = ?");
        try {
            find.setString(1, collectionName);
            ResultSet result = find.executeQuery();
            if (result.next()) {
                collectionId = AdvancedIds.fromBytes(result.getBytes(1));
            }
            result.close();
        } finally {
            find.close();
        }
        long now = System.currentTimeMillis();
        if (collectionId == null) {
            collectionId = Ids.newId();
            PreparedStatement insert = AdvancedJdbc.prepare(connection,
                    "INSERT INTO conversation_collections (id, name, metadata_json, created_at, "
                    + "updated_at) VALUES (?, ?, '{}', ?, ?)");
            try {
                insert.setBytes(1, AdvancedIds.toBytes(collectionId));
                insert.setString(2, collectionName);
                insert.setLong(3, now);
                insert.setLong(4, now);
                insert.executeUpdate();
            } finally {
                insert.close();
            }
        }
        PreparedStatement link = AdvancedJdbc.prepare(connection,
                "MERGE INTO conversation_collection_members "
                + "(collection_id, conversation_id, added_at) KEY(collection_id, conversation_id) "
                + "VALUES (?, ?, ?)");
        try {
            link.setBytes(1, AdvancedIds.toBytes(collectionId));
            link.setBytes(2, AdvancedIds.toBytes(conversationId));
            link.setLong(3, now);
            link.executeUpdate();
        } finally {
            link.close();
        }
    }

    private byte[] sourceHash(Map<String, String> conversation, List<Map<String, String>> messages) {
        StringBuilder canonical = new StringBuilder();
        this.append(canonical, conversation.get("id"));
        this.append(canonical, conversation.get("mode"));
        this.append(canonical, conversation.get("title"));
        for (int index = 0; index < messages.size(); index++) {
            Map<String, String> fields = messages.get(index);
            this.append(canonical, fields.get("sequenceNo"));
            this.append(canonical, fields.get("parentMessageId"));
            this.append(canonical, fields.get("role"));
            this.append(canonical, fields.get("text"));
            this.append(canonical, fields.get("contentJson"));
            this.append(canonical, fields.get("createdAt"));
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return digest.digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private UUID idFromHash(byte[] hash) {
        if (hash.length < 16) {
            throw new IllegalStateException("Source hash is too short");
        }
        ByteBuffer buffer = ByteBuffer.wrap(hash, 0, 16);
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    private String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (int index = 0; index < bytes.length; index++) {
            int value = bytes[index] & 0xFF;
            result.append(HEX[value >> 4]);
            result.append(HEX[value & 0x0F]);
        }
        return result.toString();
    }

    private void append(StringBuilder builder, String value) {
        builder.append(this.text(value));
        builder.append(SEPARATOR);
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

    private boolean parseBoolean(String value) {
        return "true".equalsIgnoreCase(this.text(value));
    }
}
