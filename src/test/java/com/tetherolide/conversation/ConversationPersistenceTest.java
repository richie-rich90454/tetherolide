package com.tetherolide.conversation;

import com.tetherolide.conversation.advanced.ConversationBrancher;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies prompt persistence and that a branch keeps only its prefix. */
public final class ConversationPersistenceTest {

    private Path directory;
    private Database database;
    private ConversationService conversations;
    private ConversationBrancher brancher;

    @BeforeEach
    public void setUp() throws Exception {
        this.directory = Files.createTempDirectory("tetherolide-persistence-");
        this.database = new Database(this.directory);
        this.database.migrate();
        this.conversations = new ConversationService(new ConversationRepository(this.database));
        this.brancher = new ConversationBrancher(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
        deleteTree(this.directory.toFile());
    }

    @Test
    public void userAndAssistantPersistInSequence() {
        Conversation conversation = this.conversations.create("Persistence", "chat");
        ChatMessage question = this.conversations.append(conversation.getId(), "user",
            "First question");
        ChatMessage answer = this.conversations.append(conversation.getId(), "assistant",
            "First answer");
        ChatMessage followUp = this.conversations.append(conversation.getId(), "user",
            "Second question");
        ChatMessage followUpAnswer = this.conversations.append(conversation.getId(), "assistant",
            "Second answer");

        List<ChatMessage> stored = this.conversations.messages(conversation.getId(), 100,
            Long.MAX_VALUE);
        Assertions.assertEquals(4, stored.size());
        Assertions.assertEquals(question.getId(), stored.get(0).getId());
        Assertions.assertEquals("user", stored.get(0).getRole());
        Assertions.assertEquals("First question", stored.get(0).getText());
        Assertions.assertEquals(answer.getId(), stored.get(1).getId());
        Assertions.assertEquals("assistant", stored.get(1).getRole());
        Assertions.assertEquals("First answer", stored.get(1).getText());
        Assertions.assertEquals(followUp.getId(), stored.get(2).getId());
        Assertions.assertEquals("user", stored.get(2).getRole());
        Assertions.assertEquals(followUpAnswer.getId(), stored.get(3).getId());
        Assertions.assertEquals("assistant", stored.get(3).getRole());
        Assertions.assertEquals("Second answer", stored.get(3).getText());
        Assertions.assertTrue(stored.get(0).getSequence() < stored.get(1).getSequence());
        Assertions.assertTrue(stored.get(1).getSequence() < stored.get(2).getSequence());
        Assertions.assertTrue(stored.get(2).getSequence() < stored.get(3).getSequence());

        // A fresh service models a restart and still sees both roles.
        ConversationService restarted =
            new ConversationService(new ConversationRepository(this.database));
        List<ChatMessage> afterRestart = restarted.messages(conversation.getId(), 100,
            Long.MAX_VALUE);
        Assertions.assertEquals(4, afterRestart.size());
        Assertions.assertEquals("user", afterRestart.get(0).getRole());
        Assertions.assertEquals("assistant", afterRestart.get(1).getRole());
    }

    @Test
    public void branchContainsOnlyPrefixThroughUserMessage() {
        Conversation conversation = this.conversations.create("Branch source", "chat");
        ChatMessage firstQuestion = this.conversations.append(conversation.getId(), "user",
            "Alpha question");
        this.conversations.append(conversation.getId(), "assistant", "Alpha answer");
        ChatMessage secondQuestion = this.conversations.append(conversation.getId(), "user",
            "Beta question");
        this.conversations.append(conversation.getId(), "assistant", "Beta answer");

        UUID branchId = this.brancher.branch(conversation.getId(), secondQuestion.getId(),
            "Branch of source");
        List<ChatMessage> prefix = this.conversations.messages(branchId, 100, Long.MAX_VALUE);
        Assertions.assertEquals(3, prefix.size());
        Assertions.assertEquals("Alpha question", prefix.get(0).getText());
        Assertions.assertEquals("Alpha answer", prefix.get(1).getText());
        Assertions.assertEquals("Beta question", prefix.get(2).getText());
        Assertions.assertEquals("user", prefix.get(2).getRole());
        Assertions.assertNotEquals(secondQuestion.getId(), prefix.get(2).getId());

        List<ChatMessage> original = this.conversations.messages(conversation.getId(), 100,
            Long.MAX_VALUE);
        Assertions.assertEquals(4, original.size());
        Assertions.assertEquals(firstQuestion.getId(), original.get(0).getId());
        Assertions.assertEquals("Beta answer", original.get(3).getText());

        boolean listed = false;
        List<Conversation> conversations = this.conversations.list(100, 0);
        for (int index = 0; index < conversations.size(); index++) {
            if (branchId.equals(conversations.get(index).getId())) {
                listed = true;
            }
        }
        Assertions.assertTrue(listed);
    }

    private static void deleteTree(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int index = 0; index < children.length; index++) {
                    deleteTree(children[index]);
                }
            }
        }
        file.delete();
    }
}
