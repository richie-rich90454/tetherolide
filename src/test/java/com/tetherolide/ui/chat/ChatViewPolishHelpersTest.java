package com.tetherolide.ui.chat;

import com.tetherolide.domain.ChatMessage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the pure helpers behind search, card navigation, export, and drop validation. */
public class ChatViewPolishHelpersTest {

    @Test
    public void searchMatchesIgnoreCaseAndTrim() {
        ArrayList<String> texts = new ArrayList<String>();
        texts.add("First answer about Java");
        texts.add("Second answer");
        texts.add(null);
        ArrayList<Integer> matches = ChatView.matchingTextIndexes(texts, "  java ");
        Assertions.assertEquals(1, matches.size());
        Assertions.assertEquals(Integer.valueOf(0), matches.get(0));
    }

    @Test
    public void emptyOrNullQueryMatchesNothing() {
        ArrayList<String> texts = new ArrayList<String>();
        texts.add("anything");
        Assertions.assertTrue(ChatView.matchingTextIndexes(texts, "").isEmpty());
        Assertions.assertTrue(ChatView.matchingTextIndexes(texts, null).isEmpty());
        Assertions.assertTrue(ChatView.matchingTextIndexes(texts, "   ").isEmpty());
        Assertions.assertTrue(ChatView.matchingTextIndexes(null, "x").isEmpty());
    }

    @Test
    public void searchKeepsEveryMatchInOrder() {
        ArrayList<String> texts = new ArrayList<String>();
        texts.add("alpha");
        texts.add("beta");
        texts.add("alpha again");
        ArrayList<Integer> matches = ChatView.matchingTextIndexes(texts, "alpha");
        Assertions.assertEquals(2, matches.size());
        Assertions.assertEquals(Integer.valueOf(0), matches.get(0));
        Assertions.assertEquals(Integer.valueOf(2), matches.get(1));
    }

    @Test
    public void navigationWrapsInBothDirections() {
        Assertions.assertEquals(0, ChatView.wrapIndex(0, 3));
        Assertions.assertEquals(1, ChatView.wrapIndex(1, 3));
        Assertions.assertEquals(0, ChatView.wrapIndex(3, 3));
        Assertions.assertEquals(2, ChatView.wrapIndex(-1, 3));
        Assertions.assertEquals(1, ChatView.wrapIndex(-2, 3));
        Assertions.assertEquals(0, ChatView.wrapIndex(5, 0));
    }

    @Test
    public void navigationClampsAtBothEnds() {
        Assertions.assertEquals(-1, ChatView.clampedIndex(0, 0));
        Assertions.assertEquals(0, ChatView.clampedIndex(-4, 3));
        Assertions.assertEquals(1, ChatView.clampedIndex(1, 3));
        Assertions.assertEquals(2, ChatView.clampedIndex(9, 3));
    }

    @Test
    public void markdownExportLabelsSpeakers() {
        String markdown = ChatView.formatConversation("markdown", "My chat", messages());
        Assertions.assertTrue(markdown.startsWith("# My chat\n\n"));
        Assertions.assertTrue(markdown.contains("**You**\n\nhello"));
        Assertions.assertTrue(markdown.contains("**Tetherolide**\n\nhi there"));
    }

    @Test
    public void textExportIsPlainAndHandlesMissingTitle() {
        String text = ChatView.formatConversation("text", null, messages());
        Assertions.assertTrue(text.startsWith("Conversation\n\n"));
        Assertions.assertTrue(text.contains("You: hello"));
        Assertions.assertTrue(text.contains("Tetherolide: hi there"));
        Assertions.assertFalse(text.contains("**"));
    }

    @Test
    public void exportWithoutMessagesKeepsItsHeading() {
        Assertions.assertEquals("# Empty\n\n",
            ChatView.formatConversation("markdown", "Empty", null));
        Assertions.assertEquals("Empty\n\n",
            ChatView.formatConversation("text", "Empty", new ArrayList<ChatMessage>()));
    }

    @Test
    public void speakerFallsBackToRole() {
        Assertions.assertEquals("You", ChatView.speakerFor("user"));
        Assertions.assertEquals("Tetherolide", ChatView.speakerFor("assistant"));
        Assertions.assertEquals("tool", ChatView.speakerFor("tool"));
        Assertions.assertEquals("Message", ChatView.speakerFor(null));
    }

    @Test
    public void dropValidationRejectsMissingDirectoriesAndOversizedFiles() {
        Assertions.assertNotNull(ChatView.attachmentProblem(false, true, 1L));
        Assertions.assertNotNull(ChatView.attachmentProblem(true, false, 1L));
        Assertions.assertNotNull(ChatView.attachmentProblem(true, true, Long.MAX_VALUE));
        Assertions.assertNull(ChatView.attachmentProblem(true, true, 1L));
    }

    private static List<ChatMessage> messages() {
        ArrayList<ChatMessage> values = new ArrayList<ChatMessage>();
        ChatMessage user = new ChatMessage();
        user.setRole("user");
        user.setText("hello");
        values.add(user);
        ChatMessage assistant = new ChatMessage();
        assistant.setRole("assistant");
        assistant.setText("hi there");
        values.add(assistant);
        return values;
    }
}
