package com.tetherolide.storage;

import com.tetherolide.domain.Conversation;
import com.tetherolide.domain.ConversationCollection;
import com.tetherolide.domain.MessagePart;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies collection membership and bounded typed-part persistence. */
public final class ConversationCollectionRepositoryTest {

    @TempDir
    Path directory;

    private Database database;
    private ConversationRepository repository;

    @BeforeEach
    public void setUp() {
        this.database = new Database(this.directory);
        this.database.migrate();
        this.repository = new ConversationRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    @Test
    public void collectionCrudAndMembershipPagingWork() {
        ConversationCollection collection = new ConversationCollection();
        collection.setName("Research");
        this.repository.saveCollection(collection);

        ConversationCollection loaded = this.repository.findCollection(collection.getId());
        Assertions.assertNotNull(loaded);
        Assertions.assertEquals("Research", loaded.getName());
        Assertions.assertEquals(1, this.repository.listCollections(10, 0).size());
        Assertions.assertEquals(1, this.repository.countCollections());

        Assertions.assertTrue(this.repository.renameCollection(collection.getId(), "Renamed"));
        Assertions.assertEquals("Renamed",
            this.repository.findCollection(collection.getId()).getName());

        ArrayList<UUID> ids = new ArrayList<UUID>();
        for (int index = 0; index < 3; index++) {
            Conversation conversation = new Conversation();
            conversation.setTitle("Thread " + index);
            conversation.setUpdatedAt(1000L + index);
            this.repository.save(conversation);
            this.repository.addToCollection(collection.getId(), conversation.getId());
            ids.add(conversation.getId());
        }

        List<Conversation> all = this.repository.collectionConversations(
            collection.getId(), 10, 0);
        Assertions.assertEquals(3, all.size());
        List<Conversation> page = this.repository.collectionConversations(
            collection.getId(), 2, 0);
        Assertions.assertEquals(2, page.size());
        List<Conversation> secondPage = this.repository.collectionConversations(
            collection.getId(), 2, 2);
        Assertions.assertEquals(1, secondPage.size());
        Assertions.assertEquals(1,
            this.repository.collectionsForConversation(ids.get(0)).size());

        Assertions.assertTrue(this.repository.removeFromCollection(
            collection.getId(), ids.get(0)));
        Assertions.assertEquals(2, this.repository.collectionConversations(
            collection.getId(), 10, 0).size());
    }

    @Test
    public void deletingCollectionKeepsItsConversations() {
        Conversation conversation = new Conversation();
        conversation.setTitle("Keep me");
        this.repository.save(conversation);
        ConversationCollection collection = new ConversationCollection();
        collection.setName("Temporary");
        this.repository.saveCollection(collection);
        this.repository.addToCollection(collection.getId(), conversation.getId());

        Assertions.assertTrue(this.repository.deleteCollection(collection.getId()));

        Assertions.assertNull(this.repository.findCollection(collection.getId()));
        Assertions.assertNotNull(this.repository.find(conversation.getId()));
        Assertions.assertEquals(0, this.repository.collectionConversations(
            collection.getId(), 10, 0).size());
    }

    @Test
    public void deletingConversationRemovesMembershipButNotCollection() {
        Conversation conversation = new Conversation();
        this.repository.save(conversation);
        ConversationCollection collection = new ConversationCollection();
        collection.setName("Survivor");
        this.repository.saveCollection(collection);
        this.repository.addToCollection(collection.getId(), conversation.getId());

        this.repository.delete(conversation.getId());

        Assertions.assertNotNull(this.repository.findCollection(collection.getId()));
        Assertions.assertEquals(0, this.repository.collectionConversations(
            collection.getId(), 10, 0).size());
    }

    @Test
    public void filteredListPagesByTitleAndFlags() {
        Conversation pinned = new Conversation();
        pinned.setTitle("Alpha pinned");
        pinned.setPinned(true);
        pinned.setUpdatedAt(3000L);
        this.repository.save(pinned);
        Conversation archived = new Conversation();
        archived.setTitle("Alpha archived");
        archived.setArchived(true);
        archived.setUpdatedAt(2000L);
        this.repository.save(archived);
        Conversation plain = new Conversation();
        plain.setTitle("Beta plain");
        plain.setUpdatedAt(1000L);
        this.repository.save(plain);

        Assertions.assertEquals(2,
            this.repository.list(10, 0, "alpha", null, null).size());
        Assertions.assertEquals(1,
            this.repository.list(10, 0, null, Boolean.TRUE, null).size());
        Assertions.assertEquals(1,
            this.repository.list(10, 0, null, null, Boolean.TRUE).size());
        Assertions.assertEquals(1,
            this.repository.list(10, 0, "alpha", null, Boolean.TRUE).size());
        Assertions.assertEquals(0,
            this.repository.list(10, 0, "missing", null, null).size());
    }

    @Test
    public void typedPartsRoundTripInOrderAndReplaceOnSave() throws Exception {
        Conversation conversation = new Conversation();
        this.repository.save(conversation);
        com.tetherolide.domain.ChatMessage message = new com.tetherolide.domain.ChatMessage();
        message.setConversationId(conversation.getId());
        message.setText("with parts");
        this.repository.appendMessage(message);

        ArrayList<MessagePart> parts = new ArrayList<MessagePart>();
        MessagePart image = new MessagePart(MessagePart.IMAGE, "");
        image.setFileName("cat.png");
        image.setMediaType("image/png");
        image.setAttachmentId(UUID.randomUUID().toString());
        image.setByteSize(2048L);
        image.setPayloadJson("{\"type\":\"image\",\"fileName\":\"cat.png\"}");
        parts.add(image);
        MessagePart code = new MessagePart(MessagePart.CODE, "int x = 1;");
        code.setLanguage("java");
        code.setPayloadJson("{\"type\":\"code\",\"language\":\"java\"}");
        parts.add(code);
        this.repository.saveParts(message.getId(), parts);

        List<MessagePart> stored = this.repository.parts(message.getId());
        Assertions.assertEquals(2, stored.size());
        Assertions.assertEquals(MessagePart.IMAGE, stored.get(0).getType());
        Assertions.assertEquals(MessagePart.CODE, stored.get(1).getType());

        ArrayList<MessagePart> replacement = new ArrayList<MessagePart>();
        replacement.add(code);
        this.repository.saveParts(message.getId(), replacement);
        Assertions.assertEquals(1, this.repository.parts(message.getId()).size());
    }
}
