package com.tetherolide.token.adapters;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import com.tetherolide.token.TokenCount;

/** Tests that reported counts are exact and missing counts fall back honestly. */
public class OfficialCountAdapterTest {

    @Test
    public void reportedCountIsExact() {
        OfficialCountAdapter adapter = new OfficialCountAdapter(
            "gpt", new FixedCountSource(42), new HeuristicAdapter());
        TokenCount count = adapter.count("anything");
        Assertions.assertEquals(42, count.getCount());
        Assertions.assertTrue(count.isExact());
        Assertions.assertTrue(adapter.isExact());
        Assertions.assertEquals("gpt", adapter.familyId());
    }

    @Test
    public void zeroProviderCountIsStillExact() {
        OfficialCountAdapter adapter = new OfficialCountAdapter(
            "gpt", new FixedCountSource(0), new HeuristicAdapter());
        TokenCount count = adapter.count("");
        Assertions.assertEquals(0, count.getCount());
        Assertions.assertTrue(count.isExact());
    }

    @Test
    public void unavailableCountFallsBackToHeuristic() {
        OfficialCountAdapter adapter = new OfficialCountAdapter(
            "claude", new UnavailableCountSource(), new HeuristicAdapter());
        TokenCount count = adapter.count("abcd");
        Assertions.assertEquals(1, count.getCount());
        Assertions.assertFalse(count.isExact());
        Assertions.assertTrue(adapter.isExact());
    }

    @Test
    public void nullSourceIsInexactAndDelegates() {
        OfficialCountAdapter adapter = new OfficialCountAdapter("gemini", null, new HeuristicAdapter());
        TokenCount count = adapter.count("abcd");
        Assertions.assertEquals(1, count.getCount());
        Assertions.assertFalse(count.isExact());
        Assertions.assertFalse(adapter.isExact());
    }

    @Test
    public void batchKeepsExactnessPerText() {
        OfficialCountAdapter exactAdapter = new OfficialCountAdapter(
            "gpt", new FixedCountSource(7), new HeuristicAdapter());
        OfficialCountAdapter estimatedAdapter = new OfficialCountAdapter(
            "gpt", new UnavailableCountSource(), new HeuristicAdapter());
        ArrayList<String> texts = new ArrayList<String>();
        texts.add("abcd");
        texts.add("你好世界");
        texts.add("hi!");
        List<TokenCount> exactBatch = exactAdapter.countBatch(texts);
        List<TokenCount> estimatedBatch = estimatedAdapter.countBatch(texts);
        Assertions.assertEquals(texts.size(), exactBatch.size());
        for (int i = 0; i < texts.size(); i++) {
            Assertions.assertEquals(7, exactBatch.get(i).getCount());
            Assertions.assertTrue(exactBatch.get(i).isExact());
            TokenCount fallback = estimatedAdapter.count(texts.get(i));
            Assertions.assertEquals(fallback.getCount(), estimatedBatch.get(i).getCount());
            Assertions.assertFalse(estimatedBatch.get(i).isExact());
        }
    }

    @Test
    public void nullBatchIsEmpty() {
        OfficialCountAdapter adapter = new OfficialCountAdapter(
            "gpt", new FixedCountSource(3), new HeuristicAdapter());
        Assertions.assertEquals(0, adapter.countBatch(null).size());
        Assertions.assertEquals(0, new HeuristicAdapter().countBatch(null).size());
    }
}
