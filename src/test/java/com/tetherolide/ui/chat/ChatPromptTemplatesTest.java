package com.tetherolide.ui.chat;

import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Guards template validation, bounded encoding, and name-based upsert/remove. */
public class ChatPromptTemplatesTest {

    @Test
    public void validTemplateHasNoProblem() {
        Assertions.assertNull(PromptTemplates.problem(
            "Review", "Be strict.", "Review this code."));
        Assertions.assertNull(PromptTemplates.problem("Prompt only", "", "text"));
        Assertions.assertNull(PromptTemplates.problem("Instruction only", "text", ""));
    }

    @Test
    public void invalidTemplatesAreRejected() {
        Assertions.assertNotNull(PromptTemplates.problem("", "a", "b"));
        Assertions.assertNotNull(PromptTemplates.problem("   ", "a", "b"));
        Assertions.assertNotNull(PromptTemplates.problem(repeat('n', 81), "a", "b"));
        Assertions.assertNotNull(PromptTemplates.problem("name", repeat('i', 4001), "b"));
        Assertions.assertNotNull(PromptTemplates.problem("name", "a", repeat('p', 20001)));
        Assertions.assertNotNull(PromptTemplates.problem("name", "", ""));
        Assertions.assertNotNull(PromptTemplates.problem(null, null, null));
    }

    @Test
    public void encodeDecodeRoundTripsQuotesAndNewlines() {
        ArrayList<PromptTemplates.PromptTemplate> templates =
            new ArrayList<PromptTemplates.PromptTemplate>();
        templates.add(new PromptTemplates.PromptTemplate("One", "line \"quoted\"",
            "first\nsecond"));
        ArrayList<PromptTemplates.PromptTemplate> decoded =
            PromptTemplates.decode(PromptTemplates.encode(templates));
        Assertions.assertEquals(1, decoded.size());
        Assertions.assertEquals("One", decoded.get(0).getName());
        Assertions.assertEquals("line \"quoted\"", decoded.get(0).getInstruction());
        Assertions.assertEquals("first\nsecond", decoded.get(0).getPrompt());
    }

    @Test
    public void malformedJsonDecodesAsEmpty() {
        Assertions.assertTrue(PromptTemplates.decode(null).isEmpty());
        Assertions.assertTrue(PromptTemplates.decode("not json").isEmpty());
        Assertions.assertTrue(PromptTemplates.decode("[{\"name\":\"\"}]").isEmpty());
    }

    @Test
    public void upsertReplacesByNameAndKeepsOrder() {
        ArrayList<PromptTemplates.PromptTemplate> templates =
            new ArrayList<PromptTemplates.PromptTemplate>();
        templates.add(new PromptTemplates.PromptTemplate("A", "a1", "ap1"));
        templates.add(new PromptTemplates.PromptTemplate("B", "b1", "bp1"));
        ArrayList<PromptTemplates.PromptTemplate> updated = PromptTemplates.upsert(
            templates, new PromptTemplates.PromptTemplate("a", "a2", "ap2"));
        Assertions.assertEquals(2, updated.size());
        Assertions.assertEquals("a", updated.get(0).getName());
        Assertions.assertEquals("a2", updated.get(0).getInstruction());
        Assertions.assertEquals("B", updated.get(1).getName());
    }

    @Test
    public void libraryIsBoundedToTheNewestTemplates() {
        ArrayList<PromptTemplates.PromptTemplate> templates =
            new ArrayList<PromptTemplates.PromptTemplate>();
        for (int index = 0; index < PromptTemplates.MAX_TEMPLATES + 5; index++) {
            templates = PromptTemplates.upsert(templates,
                new PromptTemplates.PromptTemplate("T" + index, "i", "p"));
        }
        Assertions.assertEquals(PromptTemplates.MAX_TEMPLATES, templates.size());
        Assertions.assertEquals("T5", templates.get(0).getName());
        Assertions.assertEquals("T" + (PromptTemplates.MAX_TEMPLATES + 4),
            templates.get(templates.size() - 1).getName());
    }

    @Test
    public void removeDropsOnlyTheNamedTemplate() {
        ArrayList<PromptTemplates.PromptTemplate> templates =
            new ArrayList<PromptTemplates.PromptTemplate>();
        templates.add(new PromptTemplates.PromptTemplate("Keep", "", "p"));
        templates.add(new PromptTemplates.PromptTemplate("Drop", "", "p"));
        ArrayList<PromptTemplates.PromptTemplate> kept =
            PromptTemplates.remove(templates, "drop");
        Assertions.assertEquals(1, kept.size());
        Assertions.assertEquals("Keep", kept.get(0).getName());
        Assertions.assertEquals(2, PromptTemplates.names(templates).size());
        Assertions.assertNull(PromptTemplates.find(kept, "Drop"));
        Assertions.assertNotNull(PromptTemplates.find(kept, "keep"));
    }

    private static String repeat(char value, int count) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < count; index++) {
            text.append(value);
        }
        return text.toString();
    }
}
