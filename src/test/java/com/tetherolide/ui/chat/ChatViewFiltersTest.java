package com.tetherolide.ui.chat;

import com.tetherolide.domain.Conversation;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the All/Pinned/Archived filter combined with the title search. */
public class ChatViewFiltersTest {

    @Test
    public void allFilterStillHonorsSearch() {
        Conversation conversation = new Conversation();
        conversation.setTitle("Alpha notes");
        Assertions.assertTrue(ChatView.conversationMatchesFilter(
            conversation, "All", "alpha notes", ""));
        Assertions.assertTrue(ChatView.conversationMatchesFilter(
            conversation, "All", "alpha notes", "notes"));
        Assertions.assertFalse(ChatView.conversationMatchesFilter(
            conversation, "All", "alpha notes", "beta"));
    }

    @Test
    public void pinnedAndArchivedFiltersUseConversationFlags() {
        Conversation conversation = new Conversation();
        conversation.setTitle("Thread");
        Assertions.assertFalse(ChatView.conversationMatchesFilter(
            conversation, "Pinned", "thread", ""));
        Assertions.assertFalse(ChatView.conversationMatchesFilter(
            conversation, "Archived", "thread", ""));
        conversation.setPinned(true);
        Assertions.assertTrue(ChatView.conversationMatchesFilter(
            conversation, "Pinned", "thread", ""));
        Assertions.assertFalse(ChatView.conversationMatchesFilter(
            conversation, "Archived", "thread", ""));
        conversation.setArchived(true);
        Assertions.assertTrue(ChatView.conversationMatchesFilter(
            conversation, "Archived", "thread", ""));
        Assertions.assertFalse(ChatView.conversationMatchesFilter(
            conversation, "Pinned", "thread", "mars"));
    }

    @Test
    public void nullConversationNeverMatches() {
        Assertions.assertFalse(ChatView.conversationMatchesFilter(null, "All", "", ""));
    }
}
