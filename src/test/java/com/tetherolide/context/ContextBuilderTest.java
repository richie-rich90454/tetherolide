package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests stable prefixes, deduplication, and budget enforcement. */
public class ContextBuilderTest {

    @Test
    public void prefixIsDeterministic() {
        ContextBuilder builder = new ContextBuilder();
        ContextSnapshot first = builder.build("system", "workspace", "[]", null, 1000);
        ContextSnapshot second = builder.build("system", "workspace", "[]", null, 1000);
        Assertions.assertEquals(first.getPrefix(), second.getPrefix());
        Assertions.assertTrue(first.getPrefix().startsWith("system"));
        Assertions.assertEquals(0, first.getMessages().size());
    }

    @Test
    public void duplicateMessagesAreDroppedAndBudgetIsRespected() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        for (int index = 0; index < 20; index++) {
            ChatMessage message = new ChatMessage();
            message.setRole("user");
            message.setText("repeat payload");
            history.add(message);
        }
        ContextBuilder builder = new ContextBuilder();
        ContextSnapshot snapshot = builder.build("system", "", "[]", history, 40);
        Assertions.assertEquals(1, snapshot.getMessages().size());
        Assertions.assertEquals(19, snapshot.getDroppedMessages());
        Assertions.assertTrue(snapshot.getTotalTokens() <= 40);
    }

    @Test
    public void toolSchemasStayInTheStablePrefix() {
        ContextBuilder builder = new ContextBuilder();
        ContextSnapshot snapshot = builder.build("system", "", "[{\"name\":\"read_file\"}]",
            new ArrayList<ChatMessage>(), 1000);
        Assertions.assertTrue(snapshot.getPrefix().contains("read_file"));
        List<String> messages = snapshot.getMessages();
        Assertions.assertEquals(0, messages.size());
    }
}
