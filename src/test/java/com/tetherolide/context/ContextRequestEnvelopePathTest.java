package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests the full ContextRequest path against the legacy overloads. */
public class ContextRequestEnvelopePathTest {

    @Test
    public void legacyOverloadOutputIsUnchangedWhenEnvelopeIsDisabled() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        history.add(message("user", "older question"));
        history.add(message("tool", "tool result text"));
        history.add(message("user", "current question"));
        ArrayList<RetrievedItem> retrieved = new ArrayList<RetrievedItem>();
        retrieved.add(new RetrievedItem("retrieved fact", 0.8, "user", "notes.txt"));

        ContextBuilder builder = new ContextBuilder();
        ContextSnapshot legacy = builder.build("system", "workspace", "[{\"name\":\"read\"}]",
            "SUMMARY", retrieved, history, 4000);

        ContextRequest request = new ContextRequest();
        request.setSystemInstruction("system");
        request.setWorkspaceInstruction("workspace");
        request.setToolsJson("[{\"name\":\"read\"}]");
        request.setSummary("SUMMARY");
        request.setRetrieved(retrieved);
        request.setHistory(history);
        request.setMaxContextTokens(4000);
        request.setUntrustedEnvelope(false);
        ContextSnapshot full = new ContextBuilder().build(request);

        Assertions.assertEquals(legacy.getPrefix(), full.getPrefix());
        Assertions.assertEquals(legacy.getMessages(), full.getMessages());
        Assertions.assertEquals(legacy.getTotalTokens(), full.getTotalTokens());
        Assertions.assertEquals(legacy.getSummary(), full.getSummary());
        Assertions.assertEquals(legacy.getRetrievedCount(), full.getRetrievedCount());
        Assertions.assertEquals(0, legacy.getUntrustedBlockCount());
        Assertions.assertEquals(0, full.getUntrustedBlockCount());
    }

    @Test
    public void callerShapedRequestEnvelopesUntrustedTextAndKeepsCurrentInputTrusted() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        history.add(message("user", "older question"));
        history.add(message("assistant", "older answer"));
        history.add(message("user", "current question"));
        ArrayList<RetrievedItem> retrieved = new ArrayList<RetrievedItem>();
        retrieved.add(new RetrievedItem("retrieved fact", 0.8, "user", "notes.txt"));

        ContextRequest request = new ContextRequest();
        request.setSystemInstruction("system rules");
        request.setToolsJson("[{\"name\":\"read\"}]");
        request.setSummary("summary text");
        request.setRetrieved(retrieved);
        request.setHistory(history);
        request.setMaxContextTokens(4000);
        ContextSnapshot snapshot = new ContextBuilder().build(request);

        Assertions.assertFalse(snapshot.getPrefix().contains("UNTRUSTED-CONTENT"));
        Assertions.assertTrue(snapshot.getPrefix().contains("system rules"));
        Assertions.assertTrue(snapshot.getPrefix().contains("read"));
        Assertions.assertTrue(snapshot.getUntrustedBlockCount() >= 3);
        List<String> messages = snapshot.getMessages();
        Assertions.assertEquals("user: current question", messages.get(messages.size() - 1));
        Assertions.assertTrue(find(messages, "older question").contains("UNTRUSTED-CONTENT"));
        Assertions.assertTrue(find(messages, "summary text").contains("UNTRUSTED-CONTENT"));
        Assertions.assertTrue(find(messages, "retrieved fact").contains("UNTRUSTED-CONTENT"));
    }

    private static ChatMessage message(String role, String text) {
        ChatMessage message = new ChatMessage();
        message.setRole(role);
        message.setText(text);
        return message;
    }

    private static String find(List<String> messages, String needle) {
        for (int index = 0; index < messages.size(); index++) {
            if (messages.get(index).contains(needle)) {
                return messages.get(index);
            }
        }
        return "";
    }
}
