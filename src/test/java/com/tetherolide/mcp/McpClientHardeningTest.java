package com.tetherolide.mcp;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Bounded stdio reads, top-level JSON classification and the child environment allow-list. */
public final class McpClientHardeningTest {

    @Test
    public void oversizedLineFailsInsteadOfBufferingForever() {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < 256 * 1024 + 32; index++) {
            text.append('x');
        }
        BufferedReader reader = new BufferedReader(new StringReader(text.toString()));
        try {
            McpClient.readBoundedLine(reader);
            Assertions.fail("an oversized line must fail the connection");
        } catch (IOException expected) {
            Assertions.assertTrue(expected.getMessage().contains("256 KiB"),
                expected.getMessage());
        }
    }

    @Test
    public void boundedLineTrimsCarriageReturnAndReportsEof() throws Exception {
        BufferedReader reader = new BufferedReader(new StringReader("hello\r\n"));
        Assertions.assertEquals("hello", McpClient.readBoundedLine(reader));
        Assertions.assertNull(McpClient.readBoundedLine(reader));
    }

    @Test
    public void errorInsideResultIsNotMisclassified() {
        String line = "{\"id\":1,\"result\":{\"error\":\"not a top-level error\"}}";
        Assertions.assertFalse(McpClient.hasTopLevelField(line, "error"));
        Assertions.assertTrue(McpClient.hasTopLevelField(line, "result"));
    }

    @Test
    public void topLevelErrorIsDetected() {
        String line = "{\"id\":1,\"error\":{\"code\":-1,\"message\":\"boom\"}}";
        Assertions.assertTrue(McpClient.hasTopLevelField(line, "error"));
        Assertions.assertFalse(McpClient.hasTopLevelField(line, "result"));
    }

    @Test
    public void childEnvironmentKeepsOnlyTheAllowList() {
        Map<String, String> environment = new HashMap<String, String>();
        environment.put("AWS_SECRET_ACCESS_KEY", "leaked");
        environment.put("OPENAI_API_KEY", "leaked");
        McpClient.copyAllowedEnvironment(environment);
        Assertions.assertFalse(environment.containsKey("AWS_SECRET_ACCESS_KEY"));
        Assertions.assertFalse(environment.containsKey("OPENAI_API_KEY"));
        for (String name : environment.keySet()) {
            boolean allowed = "PATH".equals(name) || "SYSTEMROOT".equals(name)
                || "TEMP".equals(name);
            Assertions.assertTrue(allowed, "unexpected inherited variable: " + name);
        }
    }
}
