package com.tetherolide.context;

import com.tetherolide.domain.ModelDescriptor;
import com.tetherolide.search.SearchHit;
import com.tetherolide.search.SearchQuery;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Tests typed context profiles and model-aware budget allocation. */
public class ContextProfileAndBudgetTest {

    @Test
    public void profilesHaveDeterministicWeights() {
        Assertions.assertEquals(100, ContextProfile.CHAT.getRetrievedWeight()
            + ContextProfile.CHAT.getHistoryWeight());
        Assertions.assertEquals(100, ContextProfile.AGENT.getRetrievedWeight()
            + ContextProfile.AGENT.getHistoryWeight());
        Assertions.assertEquals(100, ContextProfile.REVIEW.getRetrievedWeight()
            + ContextProfile.REVIEW.getHistoryWeight());
        Assertions.assertEquals(-1, ContextProfile.CHAT.getRetrievalDepthDelta());
        Assertions.assertEquals(0, ContextProfile.AGENT.getRetrievalDepthDelta());
        Assertions.assertEquals(2, ContextProfile.REVIEW.getRetrievalDepthDelta());
        Assertions.assertSame(ContextProfile.REVIEW, ContextProfile.forName("review"));
        Assertions.assertSame(ContextProfile.CHAT, ContextProfile.forName(null));
    }

    @Test
    public void retrievalDepthFollowsTheProfile() {
        ArrayList<SearchHit> hits = new ArrayList<SearchHit>();
        for (int index = 0; index < 10; index++) {
            hits.add(hit("memory " + index, 1.0 - index * 0.01));
        }
        ContextRetriever retriever = new ContextRetriever(new FakeHistorySearch(hits),
            5, 512, null);

        Assertions.assertEquals(4,
            retriever.retrieve("recall", null, ContextProfile.CHAT).size());
        Assertions.assertEquals(5,
            retriever.retrieve("recall", null, ContextProfile.AGENT).size());
        Assertions.assertEquals(7,
            retriever.retrieve("recall", null, ContextProfile.REVIEW).size());
        Assertions.assertEquals(5, retriever.retrieve("recall", null).size());
    }

    @Test
    public void knownModelWindowCapsTheBudget() {
        ModelDescriptor model = new ModelDescriptor();
        model.setContextWindow(2000L);

        ContextBudgetPlan plan = ContextBudgetPlan.forProfile(8000, 100,
            ContextProfile.CHAT, model);

        Assertions.assertTrue(plan.isModelWindowKnown());
        Assertions.assertFalse(plan.isConservative());
        Assertions.assertEquals(976, plan.getTotalBudget());
        Assertions.assertEquals(2000L, plan.getModelWindow());
    }

    @Test
    public void unknownModelWindowFallsBackConservatively() {
        ContextBudgetPlan plan = ContextBudgetPlan.forProfile(1000, 200,
            ContextProfile.AGENT, null);

        Assertions.assertFalse(plan.isModelWindowKnown());
        Assertions.assertTrue(plan.isConservative());
        Assertions.assertEquals(1000, plan.getTotalBudget());
        Assertions.assertEquals(360, plan.getRetrievedBudget());
        Assertions.assertEquals(440, plan.getHistoryBudget());
        Assertions.assertTrue(plan.isSplit());
    }

    @Test
    public void legacyPlanSharesOnePool() {
        ContextBudgetPlan plan = ContextBudgetPlan.legacy(1000, 200);

        Assertions.assertFalse(plan.isSplit());
        Assertions.assertEquals(800, plan.getRetrievedBudget());
        Assertions.assertEquals(800, plan.getHistoryBudget());
        Assertions.assertTrue(plan.isConservative());
    }

    private static SearchHit hit(String text, double score) {
        SearchHit hit = new SearchHit();
        hit.setMessageId(UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8)));
        hit.setRole("user");
        hit.setSnippet(text);
        hit.setScore(score);
        hit.setCreatedAt(1000L);
        return hit;
    }

    private static final class FakeHistorySearch implements ContextRetriever.HistorySearch {
        private final List<SearchHit> hits;

        FakeHistorySearch(List<SearchHit> hitsValue) {
            this.hits = hitsValue;
        }

        public List<SearchHit> find(SearchQuery query) {
            return this.hits;
        }
    }
}
