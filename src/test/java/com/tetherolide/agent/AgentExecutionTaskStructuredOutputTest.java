package com.tetherolide.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** A JSON response format must stay opt-in so native tool calling keeps working. */
class AgentExecutionTaskStructuredOutputTest {

    @Test
    void agentNeverForcesAResponseFormat() throws IOException {
        String source = new String(Files.readAllBytes(
            Paths.get("src/main/java/com/tetherolide/agent/AgentExecutionTask.java")),
            StandardCharsets.UTF_8);
        Assertions.assertFalse(source.contains("requestJsonSchema("),
            "The agent must not force a JSON schema on tool turns");
        Assertions.assertFalse(source.contains("setResponseFormat("),
            "The agent must not force a response format");
    }
}
