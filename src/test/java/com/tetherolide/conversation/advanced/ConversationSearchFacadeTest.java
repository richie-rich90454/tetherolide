package com.tetherolide.conversation.advanced;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies bounded, paginated search results. */
public final class ConversationSearchFacadeTest {

    private Path directory;
    private Database database;
    private ConversationRepository conversations;
    private ConversationSearchFacade facade;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = AdvancedTestSupport.tempDirectory("tetherolide-search-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationRepository(this.database);
        this.facade = new ConversationSearchFacade(this.conversations);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        AdvancedTestSupport.deleteTree(this.directory);
    }

    @Test
    public void searchReturnsBoundedPages() {
        Conversation conversation = AdvancedTestSupport.conversation(this.database, "Searchable");
        this.conversations.appendMessage(
                AdvancedTestSupport.message(conversation, "alpha red", 1000L));
        this.conversations.appendMessage(
                AdvancedTestSupport.message(conversation, "alpha blue", 2000L));
        this.conversations.appendMessage(
                AdvancedTestSupport.message(conversation, "beta green", 3000L));

        Assertions.assertEquals(2, this.facade.count("alpha"));
        List<ChatMessage> firstPage = this.facade.search("alpha", 0, 1);
        Assertions.assertEquals(1, firstPage.size());
        Assertions.assertEquals("alpha blue", firstPage.get(0).getText());
        List<ChatMessage> secondPage = this.facade.search("alpha", 1, 1);
        Assertions.assertEquals(1, secondPage.size());
        Assertions.assertEquals("alpha red", secondPage.get(0).getText());
        Assertions.assertEquals(2, this.facade.search("alpha", 0, 1000).size());
        Assertions.assertEquals(0, this.facade.search("alpha", 0, 0).size());
        Assertions.assertEquals(1, this.facade.search("alpha", -1, 1).size());
    }
}
