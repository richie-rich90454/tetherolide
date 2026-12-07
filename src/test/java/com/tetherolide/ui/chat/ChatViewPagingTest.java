package com.tetherolide.ui.chat;

import com.tetherolide.domain.ChatMessage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards the pure title-filter and message-paging helpers without starting JavaFX. */
public class ChatViewPagingTest {

    @Test
    public void normalizedTitleAndMatchingAreCaseInsensitive() {
        Assertions.assertEquals("", ChatView.normalizedTitle(null));
        Assertions.assertEquals("hello world", ChatView.normalizedTitle("Hello World"));
        Assertions.assertTrue(ChatView.titleMatches("hello world", "world"));
        Assertions.assertFalse(ChatView.titleMatches("hello world", "mars"));
        Assertions.assertTrue(ChatView.titleMatches("anything", ""));
    }

    @Test
    public void oldestSequenceFollowsTheLoadedWindow() {
        Assertions.assertEquals(0L, ChatView.oldestSequence(new ArrayList<ChatMessage>()));
        List<ChatMessage> page = page(10);
        Assertions.assertEquals(1L, ChatView.oldestSequence(page));
    }

    @Test
    public void earlierPageExistsOnlyWhenTheWindowIsFull() {
        Assertions.assertFalse(ChatView.hasEarlierPage(page(99)));
        Assertions.assertTrue(ChatView.hasEarlierPage(page(100)));
        Assertions.assertTrue(ChatView.hasEarlierPage(page(140)));
    }

    private List<ChatMessage> page(int size) {
        ArrayList<ChatMessage> messages = new ArrayList<ChatMessage>();
        for (int index = 0; index < size; index++) {
            ChatMessage message = new ChatMessage();
            message.setSequence(index + 1);
            messages.add(message);
        }
        return messages;
    }
}
