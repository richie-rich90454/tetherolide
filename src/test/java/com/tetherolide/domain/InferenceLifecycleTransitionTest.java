package com.tetherolide.domain;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Lifecycle transitions must be explicit: no revival after a terminal state. */
public final class InferenceLifecycleTransitionTest {

    @Test
    public void createdCanStartFailOrCancel() {
        Assertions.assertTrue(InferenceLifecycle.CREATED.canTransitionTo(InferenceLifecycle.RUNNING));
        Assertions.assertTrue(InferenceLifecycle.CREATED.canTransitionTo(InferenceLifecycle.FAILED));
        Assertions.assertTrue(InferenceLifecycle.CREATED.canTransitionTo(InferenceLifecycle.CANCELLED));
    }

    @Test
    public void runningCanFinishInEveryTerminalState() {
        Assertions.assertTrue(InferenceLifecycle.RUNNING.canTransitionTo(InferenceLifecycle.COMPLETED));
        Assertions.assertTrue(InferenceLifecycle.RUNNING.canTransitionTo(InferenceLifecycle.FAILED));
        Assertions.assertTrue(InferenceLifecycle.RUNNING.canTransitionTo(InferenceLifecycle.CANCELLED));
    }

    @Test
    public void invalidTransitionsAreRejected() {
        Assertions.assertFalse(InferenceLifecycle.RUNNING.canTransitionTo(InferenceLifecycle.CREATED));
        Assertions.assertFalse(InferenceLifecycle.CREATED.canTransitionTo(InferenceLifecycle.COMPLETED));
        Assertions.assertFalse(InferenceLifecycle.COMPLETED.canTransitionTo(InferenceLifecycle.RUNNING));
        Assertions.assertFalse(InferenceLifecycle.FAILED.canTransitionTo(InferenceLifecycle.CANCELLED));
        Assertions.assertFalse(InferenceLifecycle.CANCELLED.canTransitionTo(InferenceLifecycle.COMPLETED));
        Assertions.assertFalse(InferenceLifecycle.RUNNING.canTransitionTo(InferenceLifecycle.RUNNING));
        Assertions.assertFalse(InferenceLifecycle.RUNNING.canTransitionTo(null));
    }

    @Test
    public void terminalStatesAreFinal() {
        Assertions.assertTrue(InferenceLifecycle.COMPLETED.isTerminal());
        Assertions.assertTrue(InferenceLifecycle.FAILED.isTerminal());
        Assertions.assertTrue(InferenceLifecycle.CANCELLED.isTerminal());
        Assertions.assertFalse(InferenceLifecycle.CREATED.isTerminal());
        Assertions.assertFalse(InferenceLifecycle.RUNNING.isTerminal());
    }

    @Test
    public void trackerKeepsStateAndReasonOfAcceptedTransitions() {
        InferenceLifecycleTracker tracker = new InferenceLifecycleTracker();
        Assertions.assertEquals(InferenceLifecycle.CREATED, tracker.getState());
        Assertions.assertEquals("", tracker.getReason());

        Assertions.assertTrue(tracker.transitionTo(InferenceLifecycle.RUNNING, "request sent"));
        Assertions.assertEquals(InferenceLifecycle.RUNNING, tracker.getState());
        Assertions.assertEquals("request sent", tracker.getReason());

        Assertions.assertFalse(tracker.transitionTo(InferenceLifecycle.CREATED, "too late"));
        Assertions.assertEquals(InferenceLifecycle.RUNNING, tracker.getState());
        Assertions.assertEquals("request sent", tracker.getReason());

        Assertions.assertTrue(tracker.transitionTo(InferenceLifecycle.CANCELLED, "user cancelled"));
        Assertions.assertTrue(tracker.isTerminal());
        Assertions.assertFalse(tracker.transitionTo(InferenceLifecycle.COMPLETED, "late chunk"));
        Assertions.assertEquals(InferenceLifecycle.CANCELLED, tracker.getState());
        Assertions.assertEquals("user cancelled", tracker.getReason());
    }
}
