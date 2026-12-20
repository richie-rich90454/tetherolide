package com.tetherolide.ui.chat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Guards where the chat-wide send and cancel shortcuts may act. */
public class ChatShortcutFocusTest {

    @Test
    public void sendIgnoresPlainTextFieldsButNotTheComposer() {
        assertFalse(ChatView.sendShortcutAllowed(true, false));
        assertTrue(ChatView.sendShortcutAllowed(true, true));
        assertTrue(ChatView.sendShortcutAllowed(false, false));
    }

    @Test
    public void cancelDefersOnlyToTheComposer() {
        assertFalse(ChatView.cancelShortcutApplies(true));
        assertTrue(ChatView.cancelShortcutApplies(false));
    }
}
