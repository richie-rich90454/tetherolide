package com.tetherolide.ui.chat;

import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the pure composition helpers behind sidebar rows, chips and dates. */
public class ChatCompositionHelpersTest {

    @Test
    public void relativeTimeStaysShortForRecentDates() {
        long now = 1700000000000L;
        Assertions.assertEquals("Just now", ChatView.relativeTime(now, now));
        Assertions.assertEquals("5m ago",
            ChatView.relativeTime(now, now - 5L * 60000L));
        Assertions.assertEquals("2h ago",
            ChatView.relativeTime(now, now - 2L * 3600000L));
        Assertions.assertEquals("3d ago",
            ChatView.relativeTime(now, now - 3L * 86400000L));
    }

    @Test
    public void relativeTimeFallsBackToADateAndNeverGoesNegative() {
        Assertions.assertEquals("Just now",
            ChatView.relativeTime(1000L, 2000L));
        String old = ChatView.relativeTime(1700000000000L, 0L);
        Assertions.assertFalse(old.contains("ago"));
        Assertions.assertTrue(old.length() > 0);
    }

    @Test
    public void monthNamesAreShortAndBounded() {
        Assertions.assertEquals("Jan", ChatView.monthShort(1));
        Assertions.assertEquals("Dec", ChatView.monthShort(12));
        Assertions.assertEquals("", ChatView.monthShort(0));
        Assertions.assertEquals("", ChatView.monthShort(13));
    }

    @Test
    public void conversationAccessibleTextSpeaksEveryFlag() {
        Assertions.assertEquals("Plan the week",
            ChatView.conversationAccessibleText("Plan the week", false, false, false));
        Assertions.assertEquals("Plan the week, unread, pinned, archived",
            ChatView.conversationAccessibleText("Plan the week", true, true, true));
        Assertions.assertEquals("Conversation, pinned",
            ChatView.conversationAccessibleText(null, false, true, false));
    }

    @Test
    public void attachmentNamesComeFromMarkersInOrder() {
        ArrayList<String> names = ChatView.attachmentMarkerNames(
            "look [attached: notes.txt] and [attached: chart.png]");
        Assertions.assertEquals(2, names.size());
        Assertions.assertEquals("notes.txt", names.get(0));
        Assertions.assertEquals("chart.png", names.get(1));
    }

    @Test
    public void attachmentNamesIgnoreMissingOrMalformedMarkers() {
        Assertions.assertTrue(ChatView.attachmentMarkerNames(null).isEmpty());
        Assertions.assertTrue(ChatView.attachmentMarkerNames("plain text").isEmpty());
        Assertions.assertTrue(ChatView.attachmentMarkerNames("[attached: open").isEmpty());
    }

    @Test
    public void removingAMarkerKeepsTheRestOfTheDraft() {
        Assertions.assertEquals("hi there",
            ChatView.removeAttachmentMarker("hi [attached: a.txt] there", "a.txt"));
        Assertions.assertEquals("[attached: b.txt]",
            ChatView.removeAttachmentMarker(
                "[attached: a.txt] [attached: b.txt]", "a.txt"));
        Assertions.assertEquals("keep me",
            ChatView.removeAttachmentMarker("keep me", "missing.txt"));
        Assertions.assertEquals("",
            ChatView.removeAttachmentMarker(null, "a.txt"));
        Assertions.assertEquals("unchanged",
            ChatView.removeAttachmentMarker("unchanged", null));
    }
}
