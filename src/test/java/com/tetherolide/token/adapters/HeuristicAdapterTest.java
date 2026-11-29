package com.tetherolide.token.adapters;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import com.tetherolide.token.TokenCount;

/** Tests conservative CJK and Latin heuristics and their exactness flags. */
public class HeuristicAdapterTest {

    @Test
    public void emptyTextHasNoTokens() {
        HeuristicAdapter adapter = new HeuristicAdapter();
        TokenCount count = adapter.count("");
        Assertions.assertEquals(0, count.getCount());
        Assertions.assertFalse(count.isExact());
        TokenCount nullCount = adapter.count(null);
        Assertions.assertEquals(0, nullCount.getCount());
        Assertions.assertFalse(nullCount.isExact());
    }

    @Test
    public void latinRunsUseFourCharactersPerToken() {
        TokenCount count = new HeuristicAdapter().count("abcd efgh");
        Assertions.assertEquals(2, count.getCount());
        Assertions.assertFalse(count.isExact());
    }

    @Test
    public void cjkHeavyTextBillsTwoTokensPerCharacter() {
        TokenCount count = new HeuristicAdapter().count("你好世界");
        Assertions.assertEquals(8, count.getCount());
        Assertions.assertFalse(count.isExact());
    }

    @Test
    public void cjkCostDropsWhenLatinTextDominates() {
        TokenCount count = new HeuristicAdapter().count("hello 你");
        Assertions.assertEquals(3, count.getCount());
        Assertions.assertFalse(count.isExact());
    }

    @Test
    public void punctuationCountsAsOneToken() {
        TokenCount count = new HeuristicAdapter().count("hi!");
        Assertions.assertEquals(2, count.getCount());
    }

    @Test
    public void batchMatchesIndividualCounts() {
        HeuristicAdapter adapter = new HeuristicAdapter();
        ArrayList<String> texts = new ArrayList<String>();
        texts.add("abcd efgh");
        texts.add("你好世界");
        texts.add("");
        texts.add(null);
        List<TokenCount> batch = adapter.countBatch(texts);
        Assertions.assertEquals(texts.size(), batch.size());
        for (int i = 0; i < texts.size(); i++) {
            TokenCount single = adapter.count(texts.get(i));
            TokenCount fromBatch = batch.get(i);
            Assertions.assertEquals(single.getCount(), fromBatch.getCount());
            Assertions.assertEquals(single.isExact(), fromBatch.isExact());
        }
    }

    @Test
    public void familyIdIsGenericAndNeverExact() {
        HeuristicAdapter adapter = new HeuristicAdapter();
        Assertions.assertEquals("generic", adapter.familyId());
        Assertions.assertFalse(adapter.isExact());
    }
}
