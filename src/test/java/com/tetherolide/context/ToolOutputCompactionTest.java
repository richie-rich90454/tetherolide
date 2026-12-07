package com.tetherolide.context;

import com.tetherolide.domain.ChatMessage;
import com.tetherolide.token.TokenEstimator;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests head/tail tool-output compaction and its wiring into ContextBuilder. */
public class ToolOutputCompactionTest {

    @Test
    public void shortToolOutputIsUnchanged() {
        ToolOutputCompactor compactor = new ToolOutputCompactor(new TokenEstimator());
        Assertions.assertEquals("short result", compactor.compact("short result", 100));
    }

    @Test
    public void longToolOutputKeepsHeadTailAndMarker() {
        StringBuilder output = new StringBuilder();
        for (int index = 0; index < 500; index++) {
            output.append("line-").append(index).append(" alpha beta gamma delta\n");
        }
        ToolOutputCompactor compactor = new ToolOutputCompactor(new TokenEstimator());

        String compacted = compactor.compact(output.toString(), 60);

        Assertions.assertTrue(compacted.contains("[tool output elided: original"));
        Assertions.assertTrue(compacted.contains("line-0 "));
        Assertions.assertTrue(compacted.contains("line-499 "));
        Assertions.assertTrue(compacted.length() < output.length());
    }

    @Test
    public void toolResultsAreCompactedBeforeTheBudgetApplies() {
        StringBuilder output = new StringBuilder();
        for (int index = 0; index < 500; index++) {
            output.append("alpha beta gamma delta\n");
        }
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        ChatMessage tool = new ChatMessage();
        tool.setRole("tool");
        tool.setText(output.toString());
        history.add(tool);

        ContextSnapshot snapshot = new ContextBuilder().build("system", "", "", history, 200);

        Assertions.assertEquals(1, snapshot.getMessages().size());
        Assertions.assertTrue(snapshot.getMessages().get(0).contains("[tool output elided"));
    }

    @Test
    public void shortToolResultKeepsExactText() {
        ArrayList<ChatMessage> history = new ArrayList<ChatMessage>();
        ChatMessage tool = new ChatMessage();
        tool.setRole("tool");
        tool.setText("short result");
        history.add(tool);

        ContextSnapshot snapshot = new ContextBuilder().build("system", "", "", history, 200);

        Assertions.assertEquals(1, snapshot.getMessages().size());
        Assertions.assertEquals("tool: short result", snapshot.getMessages().get(0));
    }
}
