package com.tetherolide.agent;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Checkpoint iterations are JSON numbers, never quoted strings. */
public final class AgentJsonNumberTest {

    @Test
    public void readsUnquotedNumericField() {
        Assertions.assertEquals(7, AgentJson.number("{\"iteration\":7,\"staging\":\"tool\"}",
            "iteration"));
        Assertions.assertEquals(0, AgentJson.number("{\"iteration\": 0}", "iteration"));
    }

    @Test
    public void quotedNumericFieldIsNotAnIteration() {
        Assertions.assertEquals(-1, AgentJson.number("{\"iteration\":\"7\"}", "iteration"));
    }

    @Test
    public void missingAndMalformedFieldsReturnMinusOne() {
        Assertions.assertEquals(-1, AgentJson.number("{\"staging\":\"tool\"}", "iteration"));
        Assertions.assertEquals(-1, AgentJson.number("{\"iteration\":nope}", "iteration"));
        Assertions.assertEquals(-1, AgentJson.number(null, "iteration"));
    }
}
