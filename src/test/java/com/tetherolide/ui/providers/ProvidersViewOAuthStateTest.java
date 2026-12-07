package com.tetherolide.ui.providers;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The manual paste flow must extract and compare the OAuth state parameter. */
public final class ProvidersViewOAuthStateTest {

    @Test
    public void parsesCodeAndStateFromRedirectUrl() {
        String url = "http://localhost/callback?code=abc123&state=xyz";
        Assertions.assertEquals("abc123", ProvidersView.authorizationCode(url));
        Assertions.assertEquals("xyz", ProvidersView.authorizationState(url));
    }

    @Test
    public void plainCodeHasNoState() {
        Assertions.assertEquals("plain-code", ProvidersView.authorizationCode("plain-code"));
        Assertions.assertEquals("", ProvidersView.authorizationState("plain-code"));
    }

    @Test
    public void urlEncodedValuesAreDecoded() {
        Assertions.assertEquals("a b", ProvidersView.authorizationCode("?code=a%20b&state=s"));
        Assertions.assertEquals("s", ProvidersView.authorizationState("?code=a%20b&state=s"));
    }

    @Test
    public void stateMismatchIsRejected() {
        Assertions.assertTrue(ProvidersView.stateMatches("expected", ""));
        Assertions.assertTrue(ProvidersView.stateMatches("expected", "expected"));
        Assertions.assertFalse(ProvidersView.stateMatches("expected", "different"));
    }
}
