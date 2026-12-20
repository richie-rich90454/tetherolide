package com.tetherolide.ui.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Guards the denial message and the safe timeout decision for tool approvals. */
public class ChatApprovalTimeoutTest {

    @Test
    public void timeoutIsOnlyReportedWhenTheWaitActuallyExpired() {
        assertTrue(ChatApprovalHandler.timedOut(0L, false));
        assertFalse(ChatApprovalHandler.timedOut(0L, true));
        assertFalse(ChatApprovalHandler.timedOut(10L, false));
    }

    @Test
    public void timeoutMessageIsUserFacing() {
        assertEquals("Approval timed out; action denied.",
            ChatApprovalHandler.TIMEOUT_MESSAGE);
    }

    @Test
    public void chatSurfacesTheTimeoutMessage() throws IOException {
        String source = read("src/main/java/com/tetherolide/ui/chat/ChatView.java");
        assertTrue(source.contains("ChatApprovalHandler.TIMEOUT_MESSAGE"));
        assertTrue(source.contains("Ui.setStatusError(statusLine"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
