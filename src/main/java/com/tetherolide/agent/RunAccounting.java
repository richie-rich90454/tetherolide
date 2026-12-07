package com.tetherolide.agent;

import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.TokenUsage;

/**
 * Bounded token and error summaries kept in run metadata. They make a run's
 * cost and final failure queryable from the run row without scanning events.
 * A dedicated column pair on agent_runs would be the better long-term schema.
 */
public final class RunAccounting {

    public static final String USAGE_KEY = "usage_v1";
    public static final String ERROR_KEY = "error_v1";
    public static final int MAX_ERROR_LENGTH = 1024;

    private RunAccounting() {
    }

    /** Folds one provider usage report into the run's cumulative totals. */
    public static void addUsage(AgentRun run, TokenUsage usage) {
        if (run == null || usage == null) {
            return;
        }
        String existing = AgentJson.field(run.getMetadataJson(), USAGE_KEY);
        long prompt = number(existing, "prompt") + usage.getPromptTokens();
        long completion = number(existing, "completion") + usage.getCompletionTokens();
        long cached = number(existing, "cached") + usage.getCachedTokens();
        long cacheCreation = number(existing, "cacheCreation") + usage.getCacheCreationTokens();
        long calls = number(existing, "calls") + 1;
        StringBuilder json = new StringBuilder("{\"prompt\":").append(prompt);
        json.append(",\"completion\":").append(completion);
        json.append(",\"cached\":").append(cached);
        json.append(",\"cacheCreation\":").append(cacheCreation);
        json.append(",\"calls\":").append(calls).append('}');
        run.setMetadataJson(AgentPlan.withField(run.getMetadataJson(), USAGE_KEY,
            AgentJson.quote(json.toString())));
    }

    /** Records the terminal error, bounded, next to the state that produced it. */
    public static void recordError(AgentRun run, String message) {
        if (run == null) {
            return;
        }
        String text = message == null ? "" : message;
        if (text.length() > MAX_ERROR_LENGTH) {
            text = text.substring(0, MAX_ERROR_LENGTH) + "[truncated]";
        }
        String state = run.getState() == null ? "UNKNOWN" : run.getState().name();
        String json = "{\"state\":" + AgentJson.quote(state) + ",\"message\":"
            + AgentJson.quote(text) + "}";
        run.setMetadataJson(AgentPlan.withField(run.getMetadataJson(), ERROR_KEY,
            AgentJson.quote(json)));
    }

    /** Total tokens recorded so far, or zero when nothing was recorded. */
    public static long totalTokens(String metadataJson) {
        String usage = AgentJson.field(metadataJson, USAGE_KEY);
        long prompt = number(usage, "prompt");
        long completion = number(usage, "completion");
        return prompt + completion;
    }

    public static long promptTokens(String metadataJson) {
        return number(AgentJson.field(metadataJson, USAGE_KEY), "prompt");
    }

    public static long modelCalls(String metadataJson) {
        return number(AgentJson.field(metadataJson, USAGE_KEY), "calls");
    }

    /** The recorded error message, or an empty string when the run did not fail. */
    public static String errorMessage(String metadataJson) {
        return AgentJson.field(AgentJson.field(metadataJson, ERROR_KEY), "message");
    }

    private static long number(String json, String key) {
        int value = AgentJson.number(json, key);
        return value < 0 ? 0L : (long) value;
    }
}
