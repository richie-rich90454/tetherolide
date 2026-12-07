package com.tetherolide.ui.chat;

import com.tetherolide.domain.Conversation;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the sidebar paging decision without starting JavaFX. */
public class ChatViewSidebarTest {

    @Test
    public void aFullConversationPageMeansMoreMayExist() {
        Assertions.assertFalse(ChatView.isFullPage(null));
        Assertions.assertFalse(ChatView.isFullPage(page(0)));
        Assertions.assertFalse(ChatView.isFullPage(page(99)));
        Assertions.assertTrue(ChatView.isFullPage(page(100)));
        Assertions.assertTrue(ChatView.isFullPage(page(140)));
    }

    private List<Conversation> page(int size) {
        ArrayList<Conversation> conversations = new ArrayList<Conversation>();
        for (int index = 0; index < size; index++) {
            Conversation conversation = new Conversation();
            conversation.setTitle("Conversation " + index);
            conversations.add(conversation);
        }
        return conversations;
    }
}
