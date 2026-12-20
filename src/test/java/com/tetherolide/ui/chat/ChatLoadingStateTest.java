package com.tetherolide.ui.chat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Guards when Send is allowed while chats, models and accounts load. */
public class ChatLoadingStateTest {

    @Test
    public void sendWaitsForEveryLoadAndForAUsableTarget() {
        assertTrue(ChatCore.sendEnabled(false, false, false, 1, true));
        assertFalse(ChatCore.sendEnabled(true, false, false, 1, true));
        assertFalse(ChatCore.sendEnabled(false, true, false, 1, true));
        assertFalse(ChatCore.sendEnabled(false, false, true, 1, true));
        assertFalse(ChatCore.sendEnabled(false, false, false, 0, true));
        assertFalse(ChatCore.sendEnabled(false, false, false, 1, false));
    }
}
