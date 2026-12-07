package com.tetherolide.provider.auth;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Refresh lifecycle bookkeeping without token material. */
public final class AuthStateTest {

    @Test
    public void refreshRecordsExpiryAndClearsThePreviousError() {
        AuthState state = new AuthState();
        state.markFailed(AuthState.ERROR_NETWORK, 100L);
        state.markRefreshed(5000L, 200L);
        Assertions.assertEquals(5000L, state.getExpiresAt());
        Assertions.assertEquals(200L, state.getLastRefreshAt());
        Assertions.assertEquals(0L, state.getLastErrorAt());
        Assertions.assertEquals(AuthState.ERROR_NONE, state.getLastErrorKind());
        Assertions.assertFalse(state.isExpired(4999L));
        Assertions.assertTrue(state.isExpired(5000L));
    }

    @Test
    public void failureKeepsTheKnownExpiryAndRecordsOnlyANormalizedKind() {
        AuthState state = new AuthState();
        state.observeExpiry(9000L);
        state.markFailed(AuthState.ERROR_REJECTED, 300L);
        Assertions.assertEquals(9000L, state.getExpiresAt());
        Assertions.assertEquals(300L, state.getLastErrorAt());
        Assertions.assertEquals(AuthState.ERROR_REJECTED, state.getLastErrorKind());
        Assertions.assertEquals(0L, state.getLastRefreshAt());
    }

    @Test
    public void unknownErrorKindIsNormalized() {
        AuthState state = new AuthState();
        state.markFailed("", 10L);
        Assertions.assertEquals(AuthState.ERROR_UNKNOWN, state.getLastErrorKind());
        state.markFailed(null, 20L);
        Assertions.assertEquals(AuthState.ERROR_UNKNOWN, state.getLastErrorKind());
    }

    @Test
    public void observeExpiryIgnoresUnknownValues() {
        AuthState state = new AuthState();
        state.observeExpiry(0L);
        Assertions.assertEquals(0L, state.getExpiresAt());
        Assertions.assertFalse(state.isExpired(Long.MAX_VALUE));
    }
}
