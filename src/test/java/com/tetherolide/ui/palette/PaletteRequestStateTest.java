package com.tetherolide.ui.palette;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Stale-result handling for background palette work. */
public final class PaletteRequestStateTest {

    @Test
    public void onlyTheNewestRequestIsAccepted() {
        PaletteRequestState state = new PaletteRequestState();
        int first = state.begin();
        int second = state.begin();
        Assertions.assertTrue(state.isLoading());
        Assertions.assertFalse(state.accept(first));
        Assertions.assertTrue(state.isLoading());
        Assertions.assertTrue(state.accept(second));
        Assertions.assertFalse(state.isLoading());
    }

    @Test
    public void cancelInvalidatesInFlightRequests() {
        PaletteRequestState state = new PaletteRequestState();
        int request = state.begin();
        state.cancel();
        Assertions.assertFalse(state.accept(request));
        Assertions.assertFalse(state.isLoading());
    }

    @Test
    public void repeatedAcceptOfSameRequestStillMatches() {
        PaletteRequestState state = new PaletteRequestState();
        int request = state.begin();
        Assertions.assertTrue(state.accept(request));
        Assertions.assertTrue(state.accept(request));
        Assertions.assertEquals(request, state.current());
    }
}
