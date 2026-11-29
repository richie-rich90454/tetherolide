package com.tetherolide.provider.auth;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies the RFC 7636 S256 transformation and verifier generation. */
public final class PkceTest {

    @Test
    public void challengeMatchesRfc7636Vector() {
        String verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        String expected = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
        Assertions.assertEquals(expected, Pkce.challenge(verifier));
    }

    @Test
    public void generatedVerifierAndChallengeUseUnreservedCharacters() {
        String alphabet =
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~";
        String verifier = Pkce.createVerifier();
        Assertions.assertEquals(43, verifier.length());
        for (int index = 0; index < verifier.length(); index++) {
            Assertions.assertTrue(alphabet.indexOf(verifier.charAt(index)) >= 0);
        }
        String challenge = Pkce.challenge(verifier);
        Assertions.assertEquals(43, challenge.length());
        Assertions.assertFalse(challenge.contains("="));
        Assertions.assertFalse(challenge.contains("+"));
        Assertions.assertFalse(challenge.contains("/"));
    }

    @Test
    public void invalidVerifierIsRejected() {
        try {
            Pkce.challenge("too-short");
            Assertions.fail("Expected an invalid verifier to be rejected");
        } catch (IllegalArgumentException expected) {
            Assertions.assertTrue(expected.getMessage().contains("43 to 128"));
        }
    }
}
