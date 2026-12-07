package com.tetherolide.usage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

/** Folds persisted usage records into totals and per-dimension breakdowns. */
public final class UsageAggregator {

    private UsageAggregator() {
    }

    /**
     * Aggregates records that carry at least one provider request. Records
     * without usage metadata are ignored so empty runs never create zero buckets.
     */
    public static UsageSummary aggregate(List<UsageRecord> records) {
        UsageBucket totals = new UsageBucket("All usage");
        HashMap<String, UsageBucket> models = new HashMap<String, UsageBucket>();
        HashMap<String, UsageBucket> providers = new HashMap<String, UsageBucket>();
        HashMap<String, UsageBucket> conversations = new HashMap<String, UsageBucket>();
        if (records != null) {
            for (int index = 0; index < records.size(); index++) {
                UsageRecord record = records.get(index);
                if (record == null || !record.hasUsage()) {
                    continue;
                }
                totals.add(record);
                bucket(models, record.getModelLabel()).add(record);
                bucket(providers, record.getProviderLabel()).add(record);
                bucket(conversations, record.getConversationLabel()).add(record);
            }
        }
        return new UsageSummary(totals, sorted(models), sorted(providers), sorted(conversations));
    }

    private static UsageBucket bucket(HashMap<String, UsageBucket> buckets, String label) {
        UsageBucket existing = buckets.get(label);
        if (existing == null) {
            existing = new UsageBucket(label);
            buckets.put(label, existing);
        }
        return existing;
    }

    private static List<UsageBucket> sorted(HashMap<String, UsageBucket> buckets) {
        ArrayList<UsageBucket> list = new ArrayList<UsageBucket>(buckets.values());
        Collections.sort(list);
        return list;
    }
}
