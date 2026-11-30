package com.tetherolide.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Untrusted error text is dropped when it may carry a credential. */
public final class ErrorTextTest {

    @Test
    public void benignMessageIsPreserved() {
        assertEquals("plugin failed", ErrorText.safe("plugin failed", "server error"));
    }

    @Test
    public void credentialBearingMessageIsReplaced() {
        assertEquals("server error",
            ErrorText.safe("invalid Authorization: Bearer secret-value", "server error"));
        assertEquals("server error", ErrorText.safe("sk-leaked-key rejected", "server error"));
        assertEquals("server error", ErrorText.safe(null, "server error"));
    }
}
