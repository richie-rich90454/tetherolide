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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies that branching copies typed parts and attachment links to the new messages. */
public final class ConversationBranchPartsTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;
    private ConversationBrancher brancher;
    private AttachmentStore attachments;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = AdvancedTestSupport.tempDirectory("tetherolide-branch-parts-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
        this.brancher = new ConversationBrancher(this.database);
        this.attachments = new AttachmentStore(this.directory.resolve("attachments"), this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        AdvancedTestSupport.deleteTree(this.directory);
    }

    @Test
    public void branchCopiesPartsAndAttachmentsForThePrefix() throws Exception {
        Conversation source = AdvancedTestSupport.conversation(this.database, "Source");
        ChatMessage first = AdvancedTestSupport.message(source, "one two", 1000L);
        this.conversations.appendMessage(first);
        ChatMessage second = AdvancedTestSupport.message(source, "three four", 2000L);
        this.conversations.appendMessage(second);
        this.insertPart(first.getId(), 0, "text", "{\"text\":\"one\"}");
        Path file = this.directory.resolve("branch.txt");
        Files.write(file, "branch payload".getBytes(StandardCharsets.UTF_8));
        Attachment attachment = this.attachments.store(file, "branch.txt", "text/plain");
        this.attachments.addReference(first.getId(), attachment.getId());

        UUID branchId = this.brancher.branch(source.getId(), first.getId(), "Branch");
        List<ChatMessage> copied = this.conversations.messages(branchId, 10, 0);
        Assertions.assertEquals(1, copied.size());
        UUID copiedMessageId = copied.get(0).getId();
        Assertions.assertNotEquals(first.getId(), copiedMessageId);

        Assertions.assertEquals(1, this.partRows(copiedMessageId));
        Assertions.assertEquals(attachment.getId(), this.attachmentRows(copiedMessageId).get(0));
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

    private int partRows(UUID messageId) throws Exception {
        Connection connection = this.database.connection();
        try {
            PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM message_parts WHERE message_id = ?");
            try {
                statement.setBytes(1, AdvancedIds.toBytes(messageId));
                ResultSet result = statement.executeQuery();
                return result.next() ? result.getInt(1) : 0;
            } finally {
                statement.close();
            }
        } finally {
            connection.close();
        }
    }

    private List<UUID> attachmentRows(UUID messageId) throws Exception {
        java.util.ArrayList<UUID> rows = new java.util.ArrayList<UUID>();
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
