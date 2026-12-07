package com.tetherolide.ui.chat;

import com.tetherolide.context.ContextSnapshot;
import com.tetherolide.context.RetrievedItem;
import com.tetherolide.domain.ChatMessage;
import com.tetherolide.token.TokenEstimator;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the read-only context breakdown without starting JavaFX. */
public class ChatViewContextReportTest {

    @Test
    public void reportListsEveryComponentWithEstimates() {
        List<ChatMessage> history = new ArrayList<ChatMessage>();
        history.add(message("hello there"));
        history.add(message("current question"));
        List<RetrievedItem> retrieved = new ArrayList<RetrievedItem>();
        retrieved.add(new RetrievedItem("a retrieved hit", 0.9));
        List<String> contextMessages = new ArrayList<String>();
        contextMessages.add("user: current question");
        ContextSnapshot snapshot = new ContextSnapshot("prefix", contextMessages,
            10L, 50L, 2, false, "summary", 1);

        ChatView.ContextReport report = ChatView.contextReport(snapshot,
            new TokenEstimator(), "system text", "", "", "summary text", retrieved,
            history, "current question");

        Assertions.assertEquals(7, report.size());
        Assertions.assertEquals("System", report.labelAt(0));
        Assertions.assertEquals("Workspace", report.labelAt(1));
        Assertions.assertEquals("Tools", report.labelAt(2));
        Assertions.assertEquals("Summary", report.labelAt(3));
        Assertions.assertEquals("Retrieved", report.labelAt(4));
        Assertions.assertEquals("History", report.labelAt(5));
        Assertions.assertEquals("Current input", report.labelAt(6));
        Assertions.assertTrue(report.countAt(0) > 0L);
        Assertions.assertTrue(report.countAt(4) > 0L);
        Assertions.assertTrue(report.countAt(5) > 0L);
        Assertions.assertTrue(report.countAt(6) > 0L);
        Assertions.assertEquals(10L, report.getPrefixTokens());
        Assertions.assertEquals(50L, report.getTotalTokens());
        Assertions.assertEquals(2, report.getDroppedMessages());
        Assertions.assertEquals(1, report.getMessageCount());
        Assertions.assertFalse(report.isExact());
    }

    private static ChatMessage message(String text) {
        ChatMessage message = new ChatMessage();
        message.setText(text);
        return message;
    }
}
