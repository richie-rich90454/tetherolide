package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.token.adapters.FixedCountSource;
import com.tetherolide.token.adapters.TokenizerRegistry;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests stable prefixes, deduplication, and budget enforcement. */
public class ContextBuilderTest {

    @Test
    public void prefixIsDeterministic() {
        ContextBuilder builder = new ContextBuilder();
        ContextSnapshot first = builder.build("system", "workspace", "[]", null, 1000);
        ContextSnapshot second = builder.build("system", "workspace", "[]", null, 1000);
        Assertions.assertEquals(first.getPrefix(), second.getPrefix());
        Assertions.assertTrue(first.getPrefix().startsWith("system"));
        Assertions.assertEquals(0, first.getMessages().size());
    }

    @Test
    public void duplicateMessagesAreDroppedAndBudgetIsRespected() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        for (int index = 0; index < 20; index++) {
            ChatMessage message = new ChatMessage();
            message.setRole("user");
            message.setText("repeat payload");
            history.add(message);
        }
        ContextBuilder builder = new ContextBuilder();
        ContextSnapshot snapshot = builder.build("system", "", "[]", history, 40);
        Assertions.assertEquals(1, snapshot.getMessages().size());
        Assertions.assertEquals(19, snapshot.getDroppedMessages());
        Assertions.assertTrue(snapshot.getTotalTokens() <= 40);
    }

    @Test
    public void toolSchemasStayInTheStablePrefix() {
        ContextBuilder builder = new ContextBuilder();
        ContextSnapshot snapshot = builder.build("system", "", "[{\"name\":\"read_file\"}]",
            new ArrayList<ChatMessage>(), 1000);
        Assertions.assertTrue(snapshot.getPrefix().contains("read_file"));
        List<String> messages = snapshot.getMessages();
        Assertions.assertEquals(0, messages.size());
    }

    @Test
    public void knownFamilySelectsItsAdapter() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(4));
        ContextBuilder builder = new ContextBuilder(registry, "gpt-4o");
        Assertions.assertEquals("gpt", builder.adapter().familyId());
        Assertions.assertTrue(builder.adapter().isExact());
        ContextSnapshot snapshot = builder.build("system", "", "[]", null, 1000);
        Assertions.assertEquals(4, snapshot.getPrefixTokens());
        Assertions.assertTrue(snapshot.isCountsExact());
    }

    @Test
    public void unknownFamilyFallsBackToHeuristic() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(42));
        ContextBuilder builder = new ContextBuilder(registry, "phi-3");
        Assertions.assertEquals("generic", builder.adapter().familyId());
        Assertions.assertFalse(builder.adapter().isExact());
        ContextSnapshot snapshot = builder.build("abcd", "", "", null, 1000);
        Assertions.assertFalse(snapshot.isCountsExact());
        Assertions.assertTrue(snapshot.getPrefixTokens() > 0);
    }

    @Test
    public void providerTotalOverridesEstimate() {
        ContextBuilder builder = new ContextBuilder();
        Assertions.assertFalse(builder.adapter().isExact());
        ContextSnapshot estimated = builder.build("system", "", "", null, 1000);
        Assertions.assertFalse(estimated.isCountsExact());
        ContextSnapshot exact = builder.build("system", "", "", null, 1000, 137L);
        Assertions.assertEquals(137, exact.getTotalTokens());
        Assertions.assertTrue(exact.isCountsExact());
        Assertions.assertEquals(estimated.getPrefix(), exact.getPrefix());
    }

    @Test
    public void adapterCountsRespectBudget() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(4));
        ContextBuilder builder = new ContextBuilder(registry, "claude-3");
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        for (int index = 0; index < 5; index++) {
            ChatMessage message = new ChatMessage();
            message.setRole("user");
            message.setText("payload " + index);
            history.add(message);
        }
        ContextSnapshot snapshot = builder.build("system", "", "", history, 10);
        Assertions.assertEquals(1, snapshot.getMessages().size());
        Assertions.assertEquals(4, snapshot.getDroppedMessages());
        Assertions.assertTrue(snapshot.getTotalTokens() <= 10);
    }

    @Test
    public void prefixDoesNotChangeAcrossBuildsOrAdapters() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(4));
        ContextBuilder estimated = new ContextBuilder();
        ContextBuilder exact = new ContextBuilder(registry, "gpt-4o");
        String first = estimated.build("system", "workspace", "[]", null, 1000).getPrefix();
        String second = estimated.build("system", "workspace", "[]", null, 1000).getPrefix();
        String other = exact.build("system", "workspace", "[]", null, 1000).getPrefix();
        Assertions.assertEquals(first, second);
        Assertions.assertEquals(first, other);
    }

    @Test
    public void summaryAndRetrievedArePlacedBeforeRecentHistory() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        history.add(message("user", "older question"));
        history.add(message("assistant", "recent answer"));
        ArrayList<RetrievedItem> retrieved = new ArrayList<RetrievedItem>();
        retrieved.add(new RetrievedItem("retrieved fact", 0.8, "user", "source-1"));

        ContextSnapshot snapshot = new ContextBuilder().build("sys", "ws", "[]",
            "SUMMARY LINE", retrieved, history, 1000);

        List<String> messages = snapshot.getMessages();
        Assertions.assertEquals(4, messages.size());
        Assertions.assertEquals("SUMMARY LINE", messages.get(0));
        Assertions.assertEquals("user: retrieved fact", messages.get(1));
        Assertions.assertEquals("user: older question", messages.get(2));
        Assertions.assertEquals("assistant: recent answer", messages.get(3));
        Assertions.assertEquals("SUMMARY LINE", snapshot.getSummary());
        Assertions.assertEquals(1, snapshot.getRetrievedCount());
    }

    @Test
    public void newOverloadMarksProvenanceAndRespectsBudget() {
        TokenizerRegistry registry = new TokenizerRegistry(new FixedCountSource(4));
        ContextBuilder builder = new ContextBuilder(registry, "gpt-4o");
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        history.add(message("user", "recent input"));
        ArrayList<RetrievedItem> retrieved = new ArrayList<RetrievedItem>();
        retrieved.add(new RetrievedItem("retrieved fact", 0.8));

        ContextSnapshot snapshot = builder.build("system", "", "", "SUMMARY",
            retrieved, history, 12);

        Assertions.assertEquals(2, snapshot.getMessages().size());
        Assertions.assertEquals("SUMMARY", snapshot.getMessages().get(0));
        Assertions.assertEquals("user: retrieved fact", snapshot.getMessages().get(1));
        Assertions.assertEquals("SUMMARY", snapshot.getSummary());
        Assertions.assertEquals(1, snapshot.getRetrievedCount());
        Assertions.assertEquals(1, snapshot.getDroppedMessages());
        Assertions.assertTrue(snapshot.getTotalTokens() <= 12);
    }

    @Test
    public void assemblyIsDeterministic() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        history.add(message("user", "first input"));
        history.add(message("assistant", "first answer"));
        ArrayList<RetrievedItem> retrieved = new ArrayList<RetrievedItem>();
        retrieved.add(new RetrievedItem("old fact", 0.3));
        ContextBuilder builder = new ContextBuilder();

        ContextSnapshot first = builder.build("system", "workspace", "[]",
            "SUMMARY", retrieved, history, 1000);
        ContextSnapshot second = builder.build("system", "workspace", "[]",
            "SUMMARY", retrieved, history, 1000);

        Assertions.assertEquals(first.getPrefix(), second.getPrefix());
        Assertions.assertEquals(first.getMessages(), second.getMessages());
        Assertions.assertEquals(first.getSummary(), second.getSummary());
        Assertions.assertEquals(first.getRetrievedCount(), second.getRetrievedCount());
    }

    @Test
    public void legacyOverloadMatchesNewOverloadWithEmptyExtras() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        history.add(message("user", "first input"));
        history.add(message("assistant", "first answer"));
        ContextBuilder builder = new ContextBuilder();

        ContextSnapshot legacy = builder.build("system", "", "[]", history, 1000);
        ContextSnapshot extended = builder.build("system", "", "[]", null, null, history, 1000);

        Assertions.assertEquals(legacy.getMessages(), extended.getMessages());
        Assertions.assertEquals(legacy.getPrefix(), extended.getPrefix());
        Assertions.assertEquals(legacy.getTotalTokens(), extended.getTotalTokens());
        Assertions.assertEquals("", extended.getSummary());
        Assertions.assertEquals(0, extended.getRetrievedCount());
    }

    private static ChatMessage message(String role, String text) {
        ChatMessage message = new ChatMessage();
        message.setRole(role);
        message.setText(text);
        return message;
    }
}
