package com.tetherolide.storage;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies conversation, message, pagination, and inverted-index behavior. */
public final class ConversationRepositoryTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = StorageTestSupport.tempDirectory("tetherolide-conversation-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        StorageTestSupport.deleteTree(this.directory);
    }

    @Test
    public void conversationRoundTripAndPaginationWork() {
        Conversation first = new Conversation();
        first.setTitle("First");
        first.setUpdatedAt(1000L);
        this.conversations.save(first);

        Conversation second = new Conversation();
        second.setTitle("Second");
        second.setUpdatedAt(2000L);
        this.conversations.save(second);

        Conversation third = new Conversation();
        third.setTitle("Third");
        third.setUpdatedAt(3000L);
        this.conversations.save(third);

        Conversation loaded = this.conversations.find(first.getId());
        Assertions.assertNotNull(loaded);
        Assertions.assertEquals("First", loaded.getTitle());
        Assertions.assertEquals(1000L, loaded.getUpdatedAt());

        List<Conversation> pageOne = this.conversations.list(2, 0);
        Assertions.assertEquals(2, pageOne.size());
        Assertions.assertEquals("Third", pageOne.get(0).getTitle());
        Assertions.assertEquals("Second", pageOne.get(1).getTitle());

        List<Conversation> pageTwo = this.conversations.list(2, 2);
        Assertions.assertEquals(1, pageTwo.size());
        Assertions.assertEquals("First", pageTwo.get(0).getTitle());
        this.conversations.save(loaded);
        Assertions.assertEquals("First", this.conversations.find(first.getId()).getTitle());
    }

    @Test
    public void messagesAreSequentialAndPaginable() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);

        this.conversations.appendMessage(this.message(conversation, "alpha beta gamma"));
        this.conversations.appendMessage(this.message(conversation, "beta delta"));
        ChatMessage third = this.message(conversation, "gamma epsilon");
        this.conversations.appendMessage(third);

        Assertions.assertEquals(3L, third.getSequence());
        List<ChatMessage> all = this.conversations.messages(conversation.getId(), 10, 0);
        Assertions.assertEquals(3, all.size());
        Assertions.assertEquals(1L, all.get(0).getSequence());
        Assertions.assertEquals("alpha beta gamma", all.get(0).getText());
        Assertions.assertEquals(3L, all.get(2).getSequence());

        List<ChatMessage> limited = this.conversations.messages(conversation.getId(), 2, 0);
        Assertions.assertEquals(2, limited.size());
        Assertions.assertEquals(2L, limited.get(0).getSequence());
        Assertions.assertEquals(3L, limited.get(1).getSequence());

        List<ChatMessage> before = this.conversations.messages(conversation.getId(), 10, 3);
        Assertions.assertEquals(2, before.size());
    }

    @Test
    public void invertedIndexSearchReturnsExpectedMessages() {
        Conversation conversation = new Conversation();
        this.conversations.save(conversation);
        ChatMessage first = this.message(conversation, "Alpha beta gamma");
        ChatMessage second = this.message(conversation, "beta Delta");
        this.conversations.appendMessage(first);
        this.conversations.appendMessage(second);

        Assertions.assertEquals(2, this.conversations.searchCount("beta"));
        Assertions.assertEquals(1, this.conversations.searchCount("alpha gamma"));
        Assertions.assertEquals(0, this.conversations.searchCount("missing"));

        List<ChatMessage> matches = this.conversations.search("beta", 10, 0);
        Assertions.assertEquals(2, matches.size());

        List<ChatMessage> secondPage = this.conversations.search("beta", 10, 1);
        Assertions.assertEquals(1, secondPage.size());

        this.conversations.indexMessage(first);
        Assertions.assertEquals(2, this.conversations.searchCount("beta"));

        this.conversations.delete(conversation.getId());
        Assertions.assertNull(this.conversations.find(conversation.getId()));
        Assertions.assertEquals(0, this.conversations.searchCount("beta"));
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
