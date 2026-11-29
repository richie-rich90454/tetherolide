package com.tetherolide.token;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests that estimates are conservative and exact counts are labeled honestly. */
public class TokenEstimatorTest {

    @Test
    public void emptyInputHasNoTokens() {
        TokenCount count = new TokenEstimator().count("");
        Assertions.assertEquals(0, count.getCount());
        Assertions.assertFalse(count.isExact());
    }

    @Test
    public void estimatesAreMarkedInexact() {
        TokenCount count = new TokenEstimator().count("Tetherolide is a local-first workspace.");
        Assertions.assertTrue(count.getCount() > 0);
        Assertions.assertFalse(count.isExact());
    }

    @Test
    public void providerCountsAreMarkedExact() {
        TokenCount count = new TokenEstimator().exact(42);
        Assertions.assertEquals(42, count.getCount());
        Assertions.assertTrue(count.isExact());
    }
}
