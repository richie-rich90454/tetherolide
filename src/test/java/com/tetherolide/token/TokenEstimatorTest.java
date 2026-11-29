package com.tetherolide.token;

import java.util.ArrayList;
import java.util.List;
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

    @Test
    public void estimatorServesAsAnInexactAdapter() {
        TokenEstimator estimator = new TokenEstimator();
        Assertions.assertEquals("generic", estimator.familyId());
        Assertions.assertFalse(estimator.isExact());
        ArrayList<String> texts = new ArrayList<String>();
        texts.add("abcd efgh");
        texts.add(null);
        List<TokenCount> batch = estimator.countBatch(texts);
        Assertions.assertEquals(2, batch.size());
        Assertions.assertEquals(estimator.count("abcd efgh").getCount(), batch.get(0).getCount());
        Assertions.assertEquals(0, batch.get(1).getCount());
    }
}
