package com.tetherolide.domain;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Failed and cancelled runs must be reachable from every live state. */
public class AgentStateTransitionTest {

    public AgentStateTransitionTest() {
    }

    @Test
    public void failedAndCancelledAreReachableFromEveryLiveState() {
        AgentState[] all = AgentState.values();
        for (int index = 0; index < all.length; index++) {
            AgentState state = all[index];
            if (state == AgentState.COMPLETED || state == AgentState.FAILED
                    || state == AgentState.CANCELLED) {
                continue;
            }
            Assertions.assertTrue(state.canTransitionTo(AgentState.FAILED),
                state.name() + " must be able to fail");
            Assertions.assertTrue(state.canTransitionTo(AgentState.CANCELLED),
                state.name() + " must be able to cancel");
        }
    }

    @Test
    public void waitingForApprovalCanReturnToTheModel() {
        Assertions.assertTrue(
            AgentState.WAITING_FOR_APPROVAL.canTransitionTo(AgentState.WAITING_FOR_MODEL));
    }

    @Test
    public void terminalStatesStayTerminal() {
        Assertions.assertFalse(AgentState.COMPLETED.canTransitionTo(AgentState.FAILED));
        Assertions.assertFalse(AgentState.FAILED.canTransitionTo(AgentState.CANCELLED));
        Assertions.assertFalse(AgentState.CANCELLED.canTransitionTo(AgentState.FAILED));
        Assertions.assertFalse(AgentState.FAILED.canTransitionTo(AgentState.FAILED));
    }
}
