package com.tetherolide.ui.agents;

import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.AgentState;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Pure run-state and text helpers for the Agents view, tested without JavaFX. */
public final class AgentsHelpersTest {

    @Test
    public void resumableStatesAreTheUnfinishedAndInterruptedOnes() {
        Assertions.assertFalse(AgentsView.isResumable(null));
        Assertions.assertTrue(AgentsView.isResumable(run(AgentState.PAUSED)));
        Assertions.assertTrue(AgentsView.isResumable(run(AgentState.WAITING_FOR_APPROVAL)));
        Assertions.assertTrue(AgentsView.isResumable(run(AgentState.CANCELLED)));
        Assertions.assertTrue(AgentsView.isResumable(run(AgentState.FAILED)));
        Assertions.assertFalse(AgentsView.isResumable(run(AgentState.EXECUTING)));
        Assertions.assertFalse(AgentsView.isResumable(run(AgentState.COMPLETED)));
    }

    @Test
    public void cancellableStatesExcludeTerminalRuns() {
        Assertions.assertFalse(AgentsView.isCancellable(null));
        Assertions.assertTrue(AgentsView.isCancellable(run(AgentState.QUEUED)));
        Assertions.assertTrue(AgentsView.isCancellable(run(AgentState.EXECUTING)));
        Assertions.assertFalse(AgentsView.isCancellable(run(AgentState.COMPLETED)));
        Assertions.assertFalse(AgentsView.isCancellable(run(AgentState.FAILED)));
        Assertions.assertFalse(AgentsView.isCancellable(run(AgentState.CANCELLED)));
    }

    @Test
    public void timestampsAreIsoOrAnExplicitUnknown() {
        Assertions.assertEquals("not recorded", AgentsView.timestampLabel(0L));
        Assertions.assertEquals("not recorded", AgentsView.timestampLabel(-5L));
        Assertions.assertNotEquals("1970-01-01T00:00:01Z", AgentsView.timestampLabel(1000L));
        Assertions.assertFalse(AgentsView.timestampLabel(1000L).isEmpty());
    }

    @Test
    public void payloadPreviewsAreSingleLineAndBounded() {
        Assertions.assertEquals("", AgentsView.shorten(null));
        Assertions.assertEquals("a b", AgentsView.shorten("a\nb"));
        StringBuilder longText = new StringBuilder();
        for (int index = 0; index < 300; index++) {
            longText.append('x');
        }
        String shortened = AgentsView.shorten(longText.toString());
        Assertions.assertTrue(shortened.endsWith("..."));
        Assertions.assertTrue(shortened.length() < longText.length());
    }

    private static AgentRun run(AgentState state) {
        AgentRun run = new AgentRun();
        run.setState(state);
        return run;
    }
}
