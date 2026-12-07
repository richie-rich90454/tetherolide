package com.tetherolide.agent;

import com.tetherolide.domain.AgentRun;
import com.tetherolide.domain.TokenUsage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies that cost and failure are queryable from run metadata. */
public final class RunAccountingTest {

    @Test
    public void usageAccumulatesAcrossModelCalls() {
        AgentRun run = new AgentRun();

        RunAccounting.addUsage(run, usage(10, 5, 2, 1));
        RunAccounting.addUsage(run, usage(7, 3, 1, 0));

        Assertions.assertEquals(25, RunAccounting.totalTokens(run.getMetadataJson()));
        Assertions.assertEquals(17, RunAccounting.promptTokens(run.getMetadataJson()));
        Assertions.assertEquals(2, RunAccounting.modelCalls(run.getMetadataJson()));
    }

    @Test
    public void errorIsBoundedAndKeepsSiblingMetadata() {
        AgentRun run = new AgentRun();
        run.setMetadataJson("{\"depth\":\"2\"}");
        run.setState(com.tetherolide.domain.AgentState.FAILED);

        StringBuilder longText = new StringBuilder();
        for (int index = 0; index < RunAccounting.MAX_ERROR_LENGTH + 50; index++) {
            longText.append('e');
        }
        RunAccounting.recordError(run, longText.toString());

        String metadata = run.getMetadataJson();
        Assertions.assertEquals("2", AgentJson.field(metadata, "depth"));
        String message = RunAccounting.errorMessage(metadata);
        Assertions.assertTrue(message.endsWith("[truncated]"));
        Assertions.assertEquals(RunAccounting.MAX_ERROR_LENGTH + "[truncated]".length(),
            message.length());
    }

    @Test
    public void absentUsageReadsAsZero() {
        Assertions.assertEquals(0, RunAccounting.totalTokens("{}"));
        Assertions.assertEquals(0, RunAccounting.modelCalls(null));
        Assertions.assertEquals("", RunAccounting.errorMessage("{}"));
    }

    private static TokenUsage usage(long prompt, long completion, long cached,
                                    long cacheCreation) {
        TokenUsage usage = new TokenUsage();
        usage.setPromptTokens(prompt);
        usage.setCompletionTokens(completion);
        usage.setCachedTokens(cached);
        usage.setCacheCreationTokens(cacheCreation);
        return usage;
    }
}
