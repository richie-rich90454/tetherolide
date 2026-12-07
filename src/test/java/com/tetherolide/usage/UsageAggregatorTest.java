package com.tetherolide.usage;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies folding of persisted usage records into totals and breakdowns. */
public final class UsageAggregatorTest {

    @Test
    public void aggregatesTotalsAndEveryDimension() {
        List<UsageRecord> records = new ArrayList<UsageRecord>();
        records.add(record("run-1", "model-a", "prov-1", "Provider One", "conv-1",
            100, 20, 40, 10, 2));
        records.add(record("run-2", "model-a", "prov-1", "Provider One", "conv-2",
            50, 5, 0, 0, 1));
        records.add(record("run-3", "model-b", "prov-2", "Provider Two", null,
            10, 1, 20, 0, 1));

        UsageSummary summary = UsageAggregator.aggregate(records);
        UsageBucket totals = summary.getTotals();
        Assertions.assertEquals(4L, totals.getRequests());
        Assertions.assertEquals(160L, totals.getPromptTokens());
        Assertions.assertEquals(26L, totals.getCompletionTokens());
        Assertions.assertEquals(60L, totals.getCachedTokens());
        Assertions.assertEquals(10L, totals.getCacheCreationTokens());
        Assertions.assertEquals(100L, totals.getUncachedTokens());
        Assertions.assertEquals(186L, totals.getTotalTokens());

        Assertions.assertEquals(2, summary.getByModel().size());
        Assertions.assertEquals("model-a", summary.getByModel().get(0).getLabel());
        Assertions.assertEquals(175L, summary.getByModel().get(0).getTotalTokens());
        Assertions.assertEquals("model-b", summary.getByModel().get(1).getLabel());

        Assertions.assertEquals(2, summary.getByProvider().size());
        Assertions.assertEquals("Provider One", summary.getByProvider().get(0).getLabel());

        Assertions.assertEquals(3, summary.getByConversation().size());
        Assertions.assertEquals("conv-1", summary.getByConversation().get(0).getLabel());
        Assertions.assertEquals(UsageRecord.UNLINKED_CONVERSATION,
            summary.getByConversation().get(2).getLabel());
    }

    @Test
    public void emptyInputYieldsZeroTotalsAndNoBuckets() {
        UsageSummary empty = UsageAggregator.aggregate(new ArrayList<UsageRecord>());
        Assertions.assertEquals(0L, empty.getTotals().getRequests());
        Assertions.assertEquals(0L, empty.getTotals().getTotalTokens());
        Assertions.assertEquals(0, empty.getByModel().size());
        Assertions.assertEquals(0, empty.getByProvider().size());
        Assertions.assertEquals(0, empty.getByConversation().size());

        UsageSummary nullInput = UsageAggregator.aggregate(null);
        Assertions.assertEquals(0L, nullInput.getTotals().getRequests());
    }

    @Test
    public void recordsWithoutUsageAreIgnored() {
        UsageRecord noUsage = UsageRecord.fromRun("run-empty", "model-a", "prov-1",
            "Provider One", 1000L, "{}");
        Assertions.assertFalse(noUsage.hasUsage());
        List<UsageRecord> records = new ArrayList<UsageRecord>();
        records.add(noUsage);
        UsageSummary summary = UsageAggregator.aggregate(records);
        Assertions.assertEquals(0L, summary.getTotals().getRequests());
        Assertions.assertEquals(0, summary.getByModel().size());
    }

    @Test
    public void uncachedTokensNeverGoNegative() {
        UsageRecord record = record("run-x", "model-a", "prov-1", "Provider One", null,
            10, 1, 30, 5, 1);
        Assertions.assertEquals(0L, record.getUncachedTokens());
    }

    private static UsageRecord record(String runId, String modelId, String providerId,
                                      String providerName, String conversationId,
                                      long prompt, long completion, long cached,
                                      long cacheCreation, long calls) {
        return UsageRecord.fromRun(runId, modelId, providerId, providerName, 1000L,
            metadata(prompt, completion, cached, cacheCreation, calls, conversationId));
    }

    private static String metadata(long prompt, long completion, long cached,
                                   long cacheCreation, long calls, String conversationId) {
        String usage = "{\"prompt\":" + prompt + ",\"completion\":" + completion
            + ",\"cached\":" + cached + ",\"cacheCreation\":" + cacheCreation
            + ",\"calls\":" + calls + "}";
        StringBuilder json = new StringBuilder("{\"usage_v1\":\"");
        json.append(usage.replace("\"", "\\\"")).append('"');
        if (conversationId != null) {
            json.append(",\"conversationId\":\"").append(conversationId).append('"');
        }
        return json.append('}').toString();
    }
}
