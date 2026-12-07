package com.tetherolide.conversation;

import com.tetherolide.conversation.advanced.ConversationExporter;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.domain.ConversationCollection;
import com.tetherolide.domain.MessagePart;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies collection export and backward-compatible import. */
public final class ConversationCollectionExportTest {

    @TempDir
    Path directory;

    private Database database;
    private ConversationRepository repository;
    private ConversationExporter exporter;

    @BeforeEach
    public void setUp() {
        this.database = new Database(this.directory);
        this.database.migrate();
        this.repository = new ConversationRepository(this.database);
        this.exporter = new ConversationExporter(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    @Test
    public void oldExportsWithoutCollectionStillImport() {
        Conversation source = new Conversation();
        source.setTitle("Legacy");
        this.repository.save(source);
        this.repository.appendMessage(message(source, "legacy text"));

        String json = this.exporter.export(source.getId());
        Assertions.assertTrue(json.contains("\"collection\":\"\""));
        String legacy = json.replace("\"collection\":\"\",", "");
        Assertions.assertFalse(legacy.contains("\"collection\""));

        UUID imported = this.exporter.importConversation(legacy);
        Assertions.assertNotNull(this.repository.find(imported));
        Assertions.assertEquals(0,
            this.repository.collectionsForConversation(imported).size());
    }

    @Test
    public void collectionFieldRecreatesMembershipOnImport() {
        Conversation source = new Conversation();
        source.setTitle("Grouped");
        this.repository.save(source);
        this.repository.appendMessage(message(source, "grouped text"));
        ConversationCollection collection = new ConversationCollection();
        collection.setName("Exported");
        this.repository.saveCollection(collection);
        this.repository.addToCollection(collection.getId(), source.getId());

        String json = this.exporter.export(source.getId());
        Assertions.assertTrue(json.contains("\"collection\":\"Exported\""));

        UUID imported = this.exporter.importConversation(json);
        List<ConversationCollection> linked = this.repository.collectionsForConversation(imported);
        Assertions.assertEquals(1, linked.size());
        Assertions.assertEquals("Exported", linked.get(0).getName());
    }

    @Test
    public void typedPartsSurviveExportAndImport() {
        Conversation source = new Conversation();
        source.setTitle("Parts");
        this.repository.save(source);
        ChatMessage message = message(source, "parts text");
        this.repository.appendMessage(message);

        ArrayList<MessagePart> parts = new ArrayList<MessagePart>();
        MessagePart image = new MessagePart(MessagePart.IMAGE, "");
        image.setFileName("cat.png");
        image.setMediaType("image/png");
        image.setPayloadJson("{\"type\":\"image\",\"fileName\":\"cat.png\"}");
        parts.add(image);
        this.repository.saveParts(message.getId(), parts);

        String json = this.exporter.export(source.getId());
        UUID imported = this.exporter.importConversation(json);
        List<ChatMessage> copied = this.repository.messages(imported, 10, 0);
        Assertions.assertEquals(1, copied.size());
        List<MessagePart> copiedParts = this.repository.parts(copied.get(0).getId());
        Assertions.assertEquals(1, copiedParts.size());
        Assertions.assertEquals(MessagePart.IMAGE, copiedParts.get(0).getType());
    }

    private ChatMessage message(Conversation conversation, String text) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setText(text);
        message.setContentJson("{\"text\":\"" + text + "\"}");
        message.setCreatedAt(System.currentTimeMillis());
        return message;
    }
}
