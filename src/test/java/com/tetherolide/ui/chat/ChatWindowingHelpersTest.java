package com.tetherolide.ui.chat;

import com.tetherolide.domain.ChatMessage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the pure window, search, and chip-cache helpers without starting JavaFX. */
public class ChatWindowingHelpersTest {

    @Test
    public void windowStartIsClampedToLoadedMessages() {
        Assertions.assertEquals(0, ChatView.windowStartFor(0, 5, 40));
        Assertions.assertEquals(0, ChatView.windowStartFor(10, 5, 40));
        Assertions.assertEquals(0, ChatView.windowStartFor(10, -3, 40));
        Assertions.assertEquals(10, ChatView.windowStartFor(50, 10, 40));
        Assertions.assertEquals(10, ChatView.windowStartFor(50, 99, 40));
        Assertions.assertEquals(0, ChatView.windowStartFor(50, 0, 0));
    }

    @Test
    public void nextWindowStartShiftsAndStopsAtTheEdges() {
        Assertions.assertEquals(0, ChatView.nextWindowStart(20, -40, 100, 40));
        Assertions.assertEquals(60, ChatView.nextWindowStart(40, 40, 100, 40));
        Assertions.assertEquals(0, ChatView.nextWindowStart(40, 40, 100, 0));
    }

    @Test
    public void queryMatchingIgnoresCaseAndWhitespace() {
        Assertions.assertTrue(ChatView.textMatchesQuery("First answer about Java", "  java "));
        Assertions.assertFalse(ChatView.textMatchesQuery("Second answer", "java"));
        Assertions.assertFalse(ChatView.textMatchesQuery(null, "java"));
        Assertions.assertFalse(ChatView.textMatchesQuery("anything", "   "));
        Assertions.assertFalse(ChatView.textMatchesQuery("anything", null));
    }

    @Test
    public void previousUserIndexLooksBackFromTheWindow() {
        List<ChatMessage> messages = thread();
        Assertions.assertEquals(2, ChatView.previousUserIndex(messages, 3));
        Assertions.assertEquals(0, ChatView.previousUserIndex(messages, 1));
        Assertions.assertEquals(-1, ChatView.previousUserIndex(messages, 0));
        Assertions.assertEquals(2, ChatView.previousUserIndex(messages, 4));
        Assertions.assertEquals(-1, ChatView.previousUserIndex(null, 2));
    }

    @Test
    public void attachmentMarkerCacheDetectsRealChangesOnly() {
        ArrayList<String> shown = new ArrayList<String>();
        shown.add("a.png");
        shown.add("b.pdf");
        ArrayList<String> same = new ArrayList<String>();
        same.add("a.png");
        same.add("b.pdf");
        ArrayList<String> reordered = new ArrayList<String>();
        reordered.add("b.pdf");
        reordered.add("a.png");
        ArrayList<String> shorter = new ArrayList<String>();
        shorter.add("a.png");
        Assertions.assertFalse(ChatView.attachmentMarkersChanged(shown, same));
        Assertions.assertTrue(ChatView.attachmentMarkersChanged(shown, reordered));
        Assertions.assertTrue(ChatView.attachmentMarkersChanged(shown, shorter));
        Assertions.assertTrue(ChatView.attachmentMarkersChanged(null, shorter));
        Assertions.assertFalse(ChatView.attachmentMarkersChanged(null, null));
    }

    private static List<ChatMessage> thread() {
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(message("user", "hello"));
        messages.add(message("assistant", "hi"));
        messages.add(message("user", "again"));
        messages.add(message("tool", "result"));
        return messages;
    }

    private static ChatMessage message(String role, String text) {
        ChatMessage message = new ChatMessage();
        message.setRole(role);
        message.setText(text);
        return message;
    }
}
