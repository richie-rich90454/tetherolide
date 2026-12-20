package com.tetherolide.ui.chat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Guards where the chat-wide send and cancel shortcuts may act. */
public class ChatShortcutFocusTest {

    @Test
    public void sendIgnoresPlainTextFieldsButNotTheComposer() {
        assertFalse(ChatShortcuts.sendAllowed(ChatShortcuts.ShortcutFocus.TEXT_INPUT));
        assertTrue(ChatShortcuts.sendAllowed(ChatShortcuts.ShortcutFocus.COMPOSER));
        assertTrue(ChatShortcuts.sendAllowed(ChatShortcuts.ShortcutFocus.ELSEWHERE));
    }

    @Test
    public void cancelDefersOnlyToTheComposer() {
        assertFalse(ChatShortcuts.cancelApplies(ChatShortcuts.ShortcutFocus.COMPOSER));
        assertTrue(ChatShortcuts.cancelApplies(ChatShortcuts.ShortcutFocus.TEXT_INPUT));
        assertTrue(ChatShortcuts.cancelApplies(ChatShortcuts.ShortcutFocus.ELSEWHERE));
    }
}
