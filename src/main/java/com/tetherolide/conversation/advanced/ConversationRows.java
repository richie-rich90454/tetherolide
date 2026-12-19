package com.tetherolide.conversation.advanced;

import com.tetherolide.domain.Ids;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reads conversation and message rows into ordered field maps. */
final class ConversationRows {

    static final int MAX_MODEL_ID_CHARS = 256;
    static final int MAX_PROVIDER_ACCOUNT_CHARS = 64;
    static final int MAX_FINISH_REASON_CHARS = 64;

    private ConversationRows() {
    }

    static Map<String, String> conversation(Connection connection, UUID conversationId)
            throws SQLException {
        PreparedStatement statement = AdvancedJdbc.prepare(connection,
                "SELECT mode, title, created_at, updated_at, pinned, archived, metadata_json, "
                + "(SELECT c.name FROM conversation_collections c "
                + "JOIN conversation_collection_members m ON m.collection_id = c.id "
                + "WHERE m.conversation_id = ? ORDER BY c.name LIMIT 1) AS collection_name "
                + "FROM conversations WHERE id = ?");
        try {
            statement.setBytes(1, AdvancedIds.toBytes(conversationId));
            statement.setBytes(2, AdvancedIds.toBytes(conversationId));
            ResultSet result = statement.executeQuery();
            if (!result.next()) {
                return null; // why: no row means no conversation
            }
            LinkedHashMap<String, String> fields = new LinkedHashMap<String, String>();
            fields.put("id", Ids.text(conversationId));
            fields.put("mode", text(result.getString("mode")));
            fields.put("title", text(result.getString("title")));
            fields.put("createdAt", Long.toString(result.getLong("created_at")));
            fields.put("updatedAt", Long.toString(result.getLong("updated_at")));
            fields.put("pinned", Boolean.toString(result.getBoolean("pinned")));
            fields.put("archived", Boolean.toString(result.getBoolean("archived")));
            fields.put("metadataJson", text(result.getString("metadata_json")));
            fields.put("collection", text(result.getString("collection_name")));
            return fields;
        } finally {
            statement.close();
        }
    }

    static List<Map<String, String>> messages(Connection connection, UUID conversationId)
            throws SQLException {
        ArrayList<Map<String, String>> messages = new ArrayList<Map<String, String>>();
        PreparedStatement statement = AdvancedJdbc.prepare(connection,
                "SELECT id, sequence_no, parent_message_id, role, text, content_version, "
                + "content_json, created_at, model_id, provider_account_id, prompt_tokens, "
                + "completion_tokens, cached_tokens, latency_millis, finish_reason "
                + "FROM messages WHERE conversation_id = ? ORDER BY sequence_no ASC");
        try {
            statement.setBytes(1, AdvancedIds.toBytes(conversationId));
            ResultSet result = statement.executeQuery();
            while (result.next()) {
                LinkedHashMap<String, String> fields = new LinkedHashMap<String, String>();
                fields.put("id", Ids.text(AdvancedIds.fromBytes(result.getBytes("id"))));
                fields.put("sequenceNo", Long.toString(result.getLong("sequence_no")));
                fields.put("parentMessageId",
                        Ids.text(AdvancedIds.fromBytes(result.getBytes("parent_message_id"))));
                fields.put("role", text(result.getString("role")));
                fields.put("text", text(result.getString("text")));
                fields.put("contentVersion", Integer.toString(result.getInt("content_version")));
                fields.put("contentJson", text(result.getString("content_json")));
                fields.put("createdAt", Long.toString(result.getLong("created_at")));
                fields.put("modelId", text(result.getString("model_id")));
                fields.put("providerAccountId", text(result.getString("provider_account_id")));
                fields.put("promptTokens", Long.toString(result.getLong("prompt_tokens")));
                fields.put("completionTokens", Long.toString(result.getLong("completion_tokens")));
                fields.put("cachedTokens", Long.toString(result.getLong("cached_tokens")));
                fields.put("latencyMillis", Long.toString(result.getLong("latency_millis")));
                fields.put("finishReason", text(result.getString("finish_reason")));
                messages.add(fields);
            }
            return messages;
        } finally {
            statement.close();
        }
    }

    private static String text(String value) {
        if (value == null) {
            return "";
        }
        return value;
    }

    /** Keeps a metadata string inside its column: null reads as unknown, long values truncate. */
    static String bounded(String value, int maxChars) {
        String safe = text(value);
        if (safe.length() <= maxChars) {
            return safe;
        }
        return safe.substring(0, maxChars);
    }
}
