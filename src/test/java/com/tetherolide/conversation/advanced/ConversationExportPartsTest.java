package com.tetherolide.conversation.advanced;

import com.tetherolide.domain.Attachment;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.domain.Ids;
import com.tetherolide.storage.AttachmentStore;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies that export/import carries typed parts and attachment links. */
public final class ConversationExportPartsTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;
    private ConversationExporter exporter;
    private AttachmentStore attachments;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = AdvancedTestSupport.tempDirectory("tetherolide-export-parts-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
        this.exporter = new ConversationExporter(this.database);
        this.attachments = new AttachmentStore(this.directory.resolve("attachments"), this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        AdvancedTestSupport.deleteTree(this.directory);
    }

    @Test
    public void roundTripRemapsPartsAndKeepsAttachmentLinks() throws Exception {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Parts");
        ChatMessage message = AdvancedTestSupport.message(source, "alpha beta", 1000L);
        this.conversations.appendMessage(message);
        this.insertPart(message.getId(), 0, "text", "{\"text\":\"alpha\"}");
        this.insertPart(message.getId(), 1, "image", "{\"url\":\"image.png\"}");
        Path file = this.directory.resolve("attachment.txt");
        Files.write(file, "attachment payload".getBytes(StandardCharsets.UTF_8));
        Attachment attachment = this.attachments.store(file, "attachment.txt", "text/plain");
        this.attachments.addReference(message.getId(), attachment.getId());

        String json = this.exporter.export(source.getId());
        UUID importedId = this.exporter.importConversation(json);

        List<ChatMessage> copied = this.conversations.messages(importedId, 10, 0);
        Assertions.assertEquals(1, copied.size());
        UUID copiedMessageId = copied.get(0).getId();
        Assertions.assertNotEquals(message.getId(), copiedMessageId);

        List<String> parts = this.partRows(copiedMessageId);
        Assertions.assertEquals(2, parts.size());
        Assertions.assertEquals("0:text:{\"text\":\"alpha\"}", parts.get(0));
        Assertions.assertEquals("1:image:{\"url\":\"image.png\"}", parts.get(1));

        List<UUID> linked = this.attachmentRows(copiedMessageId);
        Assertions.assertEquals(1, linked.size());
        Assertions.assertEquals(attachment.getId(), linked.get(0));
    }

    @Test
    public void oldExportWithoutPartsOrAttachmentsStillImports() throws Exception {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Legacy");
        this.conversations.appendMessage(
                AdvancedTestSupport.message(source, "legacy alpha", 1000L));
        String json = this.exporter.export(source.getId());
        String legacy = json.replace(",\"parts\":[],\"attachments\":[]", "");
        Assertions.assertFalse(legacy.contains("\"parts\""));

        UUID importedId = this.exporter.importConversation(legacy);

        Assertions.assertEquals(1, this.conversations.messages(importedId, 10, 0).size());
    }

    private void insertPart(UUID messageId, int partIndex, String partType, String payload)
            throws Exception {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO message_parts (id, message_id, part_index, part_type, payload_json) "
                    + "VALUES (?, ?, ?, ?, ?)");
            try {
                statement.setBytes(1, AdvancedIds.toBytes(Ids.newId()));
                statement.setBytes(2, AdvancedIds.toBytes(messageId));
                statement.setInt(3, partIndex);
                statement.setString(4, partType);
                statement.setString(5, payload);
                statement.executeUpdate();
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private List<String> partRows(UUID messageId) throws Exception {
        ArrayList<String> rows = new ArrayList<String>();
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                    "SELECT part_index, part_type, payload_json FROM message_parts "
                    + "WHERE message_id = ? ORDER BY part_index");
            try {
                statement.setBytes(1, AdvancedIds.toBytes(messageId));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    rows.add(result.getInt(1) + ":" + result.getString(2) + ":"
                            + result.getString(3));
                }
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
        return rows;
    }

    private List<UUID> attachmentRows(UUID messageId) throws Exception {
        ArrayList<UUID> rows = new ArrayList<UUID>();
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                    "SELECT attachment_id FROM message_attachments WHERE message_id = ?");
            try {
                statement.setBytes(1, AdvancedIds.toBytes(messageId));
                ResultSet result = statement.executeQuery();
                while (result.next()) {
                    rows.add(AdvancedIds.fromBytes(result.getBytes(1)));
                }
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
        return rows;
    }
}
