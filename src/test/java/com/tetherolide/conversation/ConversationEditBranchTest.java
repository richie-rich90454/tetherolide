package com.tetherolide.conversation;

import com.tetherolide.conversation.advanced.ConversationBrancher;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.domain.Conversation;
import com.tetherolide.storage.ConversationRepository;
import com.tetherolide.storage.Database;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies that editing a user message branches instead of mutating history. */
public final class ConversationEditBranchTest {

    @TempDir
    Path directory;

    private Database database;
    private ConversationRepository repository;
    private ConversationBrancher brancher;

    @BeforeEach
    public void setUp() {
        this.database = new Database(this.directory);
        this.database.migrate();
        this.repository = new ConversationRepository(this.database);
        this.brancher = new ConversationBrancher(this.database);
    }

    @AfterEach
    public void tearDown() {
        this.database.close();
    }

    @Test
    public void editCopiesPrefixAndAppendsEditedUserMessage() {
        Conversation source = new Conversation();
        source.setTitle("Source");
        this.repository.save(source);
        ChatMessage first = message(source, "user", "one");
        this.repository.appendMessage(first);
        ChatMessage second = message(source, "user", "two");
        this.repository.appendMessage(second);
        ChatMessage third = message(source, "assistant", "answer");
        this.repository.appendMessage(third);

        UUID branchId = this.brancher.editMessage(source.getId(), second.getId(), "two edited");

        List<ChatMessage> branch = this.repository.messages(branchId, 10, 0);
        Assertions.assertEquals(2, branch.size());
        Assertions.assertEquals("one", branch.get(0).getText());
        Assertions.assertEquals("two edited", branch.get(1).getText());
        Assertions.assertEquals("user", branch.get(1).getRole());
        Assertions.assertEquals(branch.get(0).getId(), branch.get(1).getParentMessageId());
        Assertions.assertEquals(2L, branch.get(1).getSequence());

        List<ChatMessage> original = this.repository.messages(source.getId(), 10, 0);
        Assertions.assertEquals(3, original.size());
        Assertions.assertEquals("two", original.get(1).getText());
        Assertions.assertEquals(second.getId(), original.get(1).getId());
    }

    @Test
    public void editingOnlyTheFirstMessageCreatesAnEmptyPrefix() {
        Conversation source = new Conversation();
        this.repository.save(source);
        ChatMessage first = message(source, "user", "hello");
        this.repository.appendMessage(first);

        UUID branchId = this.brancher.editMessage(source.getId(), first.getId(), "hello edited");
        List<ChatMessage> branch = this.repository.messages(branchId, 10, 0);
        Assertions.assertEquals(1, branch.size());
        Assertions.assertEquals("hello edited", branch.get(0).getText());
        Assertions.assertNull(branch.get(0).getParentMessageId());
    }

    @Test
    public void editingAnAssistantMessageIsRejected() {
        Conversation source = new Conversation();
        this.repository.save(source);
        ChatMessage answer = message(source, "assistant", "answer");
        this.repository.appendMessage(answer);
        try {
            this.brancher.editMessage(source.getId(), answer.getId(), "changed");
            Assertions.fail("Assistant messages must not be editable");
        } catch (IllegalArgumentException expected) {
            Assertions.assertTrue(expected.getMessage().contains("user"));
        }
    }

    private ChatMessage message(Conversation conversation, String role, String text) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setRole(role);
        message.setText(text);
        message.setContentJson("{\"text\":\"" + text + "\"}");
        message.setCreatedAt(System.currentTimeMillis());
        return message;
    }
}
