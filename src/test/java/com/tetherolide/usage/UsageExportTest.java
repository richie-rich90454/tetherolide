package com.tetherolide.usage;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies CSV and JSON rendering, escaping, and the empty case. */
public final class UsageExportTest {

    @Test
    public void csvCarriesHeaderTotalAndEscapedLabels() {
        UsageSummary summary = UsageAggregator.aggregate(records());
        String csv = UsageExport.toCsv(summary);
        Assertions.assertTrue(csv.startsWith(UsageExport.CSV_HEADER + "\n"));
        Assertions.assertTrue(csv.contains("total,All usage,2,"));
        Assertions.assertTrue(csv.contains("model,"));
        Assertions.assertTrue(csv.contains("\"model,\"\"quoted\"\"\""));
        Assertions.assertTrue(csv.contains("provider,Provider One,"));
    }

    @Test
    public void jsonCarriesEverySectionAndEscapesStrings() {
        UsageSummary summary = UsageAggregator.aggregate(records());
        String json = UsageExport.toJson(summary);
        Assertions.assertTrue(json.contains("\"totals\":"));
        Assertions.assertTrue(json.contains("\"byModel\":"));
        Assertions.assertTrue(json.contains("\"byProvider\":"));
        Assertions.assertTrue(json.contains("\"byConversation\":"));
        Assertions.assertTrue(json.contains("\"model,\\\"quoted\\\"\""));
        Assertions.assertTrue(json.contains("\"requests\": 2"));
    }

    @Test
    public void emptySummaryStillRendersValidSections() {
        UsageSummary empty = UsageAggregator.aggregate(new ArrayList<UsageRecord>());
        String csv = UsageExport.toCsv(empty);
        Assertions.assertEquals(2, csv.split("\n").length);
        Assertions.assertTrue(csv.contains("total,All usage,0,0,0,0,0,0,0"));
        String json = UsageExport.toJson(empty);
        Assertions.assertTrue(json.contains("\"byModel\": []"));
        Assertions.assertTrue(json.contains("\"byProvider\": []"));
    }

    private static List<UsageRecord> records() {
        List<UsageRecord> records = new ArrayList<UsageRecord>();
        records.add(record("run-1", "model,\"quoted\"", "prov-1", "Provider One",
            "conv-1", 100, 20, 40, 10, 1));
        records.add(record("run-2", "model-b", "prov-2", "Provider Two",
            "conv-2", 50, 5, 0, 0, 1));
        return records;
    }

    private static UsageRecord record(String runId, String modelId, String providerId,
                                      String providerName, String conversationId,
                                      long prompt, long completion, long cached,
                                      long cacheCreation, long calls) {
        String usage = "{\"prompt\":" + prompt + ",\"completion\":" + completion
            + ",\"cached\":" + cached + ",\"cacheCreation\":" + cacheCreation
            + ",\"calls\":" + calls + "}";
        String metadata = "{\"usage_v1\":\"" + usage.replace("\"", "\\\"")
            + "\",\"conversationId\":\"" + conversationId + "\"}";
        return UsageRecord.fromRun(runId, modelId, providerId, providerName, 1000L, metadata);
    }
}
