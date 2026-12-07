package com.tetherolide.usage;

import java.util.List;

/**
 * Renders an aggregated summary as CSV or JSON.
 *
 * <p>Only labels and counters are written: model ids, provider names, and
 * conversation ids. No credentials, endpoints, or message text are included.</p>
 */
public final class UsageExport {

    public static final String CSV_HEADER =
        "scope,label,requests,prompt_tokens,completion_tokens,cached_tokens,"
        + "cache_creation_tokens,uncached_tokens,total_tokens";

    private UsageExport() {
    }

    public static String toCsv(UsageSummary summary) {
        StringBuilder csv = new StringBuilder(CSV_HEADER);
        csv.append('\n');
        appendCsvRow(csv, "total", summary.getTotals());
        appendCsvRows(csv, "model", summary.getByModel());
        appendCsvRows(csv, "provider", summary.getByProvider());
        appendCsvRows(csv, "conversation", summary.getByConversation());
        return csv.toString();
    }

    public static String toJson(UsageSummary summary) {
        StringBuilder json = new StringBuilder("{\n");
        json.append("  \"totals\": ");
        appendJsonBucket(json, summary.getTotals());
        json.append(",\n  \"byModel\": ");
        appendJsonArray(json, summary.getByModel());
        json.append(",\n  \"byProvider\": ");
        appendJsonArray(json, summary.getByProvider());
        json.append(",\n  \"byConversation\": ");
        appendJsonArray(json, summary.getByConversation());
        json.append("\n}\n");
        return json.toString();
    }

    private static void appendCsvRows(StringBuilder csv, String scope, List<UsageBucket> buckets) {
        for (int index = 0; index < buckets.size(); index++) {
            appendCsvRow(csv, scope, buckets.get(index));
        }
    }

    private static void appendCsvRow(StringBuilder csv, String scope, UsageBucket bucket) {
        csv.append(scope).append(',');
        csv.append(csvValue(bucket.getLabel())).append(',');
        csv.append(bucket.getRequests()).append(',');
        csv.append(bucket.getPromptTokens()).append(',');
        csv.append(bucket.getCompletionTokens()).append(',');
        csv.append(bucket.getCachedTokens()).append(',');
        csv.append(bucket.getCacheCreationTokens()).append(',');
        csv.append(bucket.getUncachedTokens()).append(',');
        csv.append(bucket.getTotalTokens()).append('\n');
    }

    private static String csvValue(String value) {
        boolean needsQuotes = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
            || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return value;
        }
        StringBuilder quoted = new StringBuilder("\"");
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '"') {
                quoted.append("\"\"");
            } else {
                quoted.append(current);
            }
        }
        return quoted.append('"').toString();
    }

    private static void appendJsonArray(StringBuilder json, List<UsageBucket> buckets) {
        json.append('[');
        for (int index = 0; index < buckets.size(); index++) {
            if (index > 0) {
                json.append(", ");
            }
            appendJsonBucket(json, buckets.get(index));
        }
        json.append(']');
    }

    private static void appendJsonBucket(StringBuilder json, UsageBucket bucket) {
        json.append("{\"label\": ").append(jsonValue(bucket.getLabel()));
        json.append(", \"requests\": ").append(bucket.getRequests());
        json.append(", \"promptTokens\": ").append(bucket.getPromptTokens());
        json.append(", \"completionTokens\": ").append(bucket.getCompletionTokens());
        json.append(", \"cachedTokens\": ").append(bucket.getCachedTokens());
        json.append(", \"cacheCreationTokens\": ").append(bucket.getCacheCreationTokens());
        json.append(", \"uncachedTokens\": ").append(bucket.getUncachedTokens());
        json.append(", \"totalTokens\": ").append(bucket.getTotalTokens());
        json.append('}');
    }

    private static String jsonValue(String value) {
        StringBuilder quoted = new StringBuilder("\"");
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '"' || current == '\\') {
                quoted.append('\\').append(current);
            } else if (current == '\n') {
                quoted.append("\\n");
            } else if (current == '\r') {
                quoted.append("\\r");
            } else if (current == '\t') {
                quoted.append("\\t");
            } else {
                quoted.append(current);
            }
        }
        return quoted.append('"').toString();
    }
}
