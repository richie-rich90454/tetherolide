package com.tetherolide.context;

import com.tetherolide.token.TokenEstimator;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests distinct prefix components and canonical prefix serialization. */
public class StablePrefixTest {

    @Test
    public void componentsRenderInFixedOrderRegardlessOfInputOrder() {
        ArrayList<ContextComponent> shuffled = new ArrayList<ContextComponent>();
        shuffled.add(new ContextComponent(ContextComponent.PROJECT, "project-line"));
        shuffled.add(new ContextComponent(ContextComponent.TOOLS, "[]"));
        shuffled.add(new ContextComponent(ContextComponent.WORKSPACE, "workspace-line"));
        shuffled.add(new ContextComponent(ContextComponent.APPLICATION, "app-line"));
        shuffled.add(new ContextComponent(ContextComponent.SYSTEM, "system-line"));

        StablePrefix prefix = new StablePrefix(shuffled, new TokenEstimator(), 0, 0);

        Assertions.assertEquals("system-line\napp-line\nworkspace-line\nTOOLS\n[]\n"
            + "PROJECT\nproject-line\n", prefix.getText());
    }

    @Test
    public void identicalInputsProduceIdenticalBytesAndSignature() {
        ArrayList<ContextComponent> firstOrder = new ArrayList<ContextComponent>();
        firstOrder.add(new ContextComponent(ContextComponent.SYSTEM, "sys"));
        firstOrder.add(new ContextComponent(ContextComponent.TOOLS, "{\"b\":1,\"a\":2}"));
        ArrayList<ContextComponent> secondOrder = new ArrayList<ContextComponent>();
        secondOrder.add(new ContextComponent(ContextComponent.TOOLS, "{\"b\":1,\"a\":2}"));
        secondOrder.add(new ContextComponent(ContextComponent.SYSTEM, "sys"));

        StablePrefix first = new StablePrefix(firstOrder, new TokenEstimator(), 0, 0);
        StablePrefix second = new StablePrefix(secondOrder, new TokenEstimator(), 0, 0);

        Assertions.assertEquals(first.getText(), second.getText());
        Assertions.assertEquals(first.getSignature(), second.getSignature());
    }

    @Test
    public void whitespaceIsNormalized() {
        ArrayList<ContextComponent> components = new ArrayList<ContextComponent>();
        components.add(new ContextComponent(ContextComponent.SYSTEM,
            "  alpha  \r\n\r\n\r\n beta\t\r\n"));

        StablePrefix prefix = new StablePrefix(components, new TokenEstimator(), 0, 0);

        Assertions.assertFalse(prefix.getText().contains("\r"));
        Assertions.assertFalse(prefix.getText().contains("\t"));
        Assertions.assertFalse(prefix.getText().contains("\n\n\n"));
        Assertions.assertTrue(prefix.getText().startsWith("alpha"));
    }

    @Test
    public void jsonKeysAreSorted() {
        ArrayList<ContextComponent> components = new ArrayList<ContextComponent>();
        components.add(new ContextComponent(ContextComponent.TOOLS,
            "{ \"b\": 1, \"a\": [ true, null ] }"));

        StablePrefix prefix = new StablePrefix(components, new TokenEstimator(), 0, 0);

        Assertions.assertTrue(prefix.getText().contains("{\"a\":[true,null],\"b\":1}"));
    }

    @Test
    public void signatureChangesWhenAComponentChanges() {
        ArrayList<ContextComponent> firstInput = new ArrayList<ContextComponent>();
        firstInput.add(new ContextComponent(ContextComponent.SYSTEM, "one"));
        ArrayList<ContextComponent> secondInput = new ArrayList<ContextComponent>();
        secondInput.add(new ContextComponent(ContextComponent.SYSTEM, "two"));

        String first = new StablePrefix(firstInput, new TokenEstimator(), 0, 0).getSignature();
        String second = new StablePrefix(secondInput, new TokenEstimator(), 0, 0).getSignature();

        Assertions.assertNotEquals(first, second);
    }

    @Test
    public void applicationAndProjectContextHaveTheirOwnBudget() {
        StringBuilder longText = new StringBuilder();
        for (int index = 0; index < 40; index++) {
            longText.append("alpha beta gamma delta\n");
        }
        ArrayList<ContextComponent> components = new ArrayList<ContextComponent>();
        components.add(new ContextComponent(ContextComponent.SYSTEM, "keep me"));
        components.add(new ContextComponent(ContextComponent.APPLICATION, longText.toString()));
        components.add(new ContextComponent(ContextComponent.PROJECT, longText.toString()));

        StablePrefix prefix = new StablePrefix(components, new TokenEstimator(), 5, 5);

        Assertions.assertTrue(prefix.getText().startsWith("keep me\n"));
        Assertions.assertTrue(prefix.getText().contains("application instructions truncated"));
        Assertions.assertTrue(prefix.getText().contains("project context truncated"));
        Assertions.assertTrue(prefix.getText().contains("original"));
    }

    @Test
    public void summaryNeverEntersTheStablePrefix() {
        ContextBuilder builder = new ContextBuilder();
        ContextSnapshot withoutSummary = builder.build("system", "workspace", "[]", null,
            null, null, 1000);
        ContextSnapshot withSummary = builder.build("system", "workspace", "[]", "SUMMARY",
            null, null, 1000);

        Assertions.assertEquals(withoutSummary.getPrefix(), withSummary.getPrefix());
        Assertions.assertFalse(withSummary.getPrefix().contains("SUMMARY"));
        Assertions.assertEquals("SUMMARY", withSummary.getSummary());
    }
}
