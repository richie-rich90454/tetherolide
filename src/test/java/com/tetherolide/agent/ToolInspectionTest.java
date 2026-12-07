package com.tetherolide.agent;

import com.tetherolide.tool.ToolResult;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Verifies the bounded verdict the engine uses before choosing the next step. */
public final class ToolInspectionTest {

    @Test
    public void successKeepsOutputLengthAndNoError() {
        ToolInspection inspection = ToolInspection.inspect(ToolResult.success("hello"));

        Assertions.assertTrue(inspection.isOk());
        Assertions.assertFalse(inspection.isTruncated());
        Assertions.assertEquals(5, inspection.getOutputLength());
        Assertions.assertEquals(-1, inspection.getExitCode());
        Assertions.assertFalse(inspection.toJson().contains("\"error\""));
    }

    @Test
    public void exitCodeAndTruncationAreReadFromToolData() {
        ToolResult result = ToolResult.success("partial");
        result.setDataJson("{\"exitCode\":2,\"truncated\":true,\"timedOut\":false}");

        ToolInspection inspection = ToolInspection.inspect(result);

        Assertions.assertTrue(inspection.isOk());
        Assertions.assertEquals(2, inspection.getExitCode());
        Assertions.assertTrue(inspection.isTruncated());
        Assertions.assertFalse(inspection.isTimedOut());
    }

    @Test
    public void oversizedOutputCountsAsTruncated() {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < ToolInspection.OUTPUT_LIMIT + 1; index++) {
            text.append('x');
        }
        ToolInspection inspection = ToolInspection.inspect(ToolResult.success(text.toString()));

        Assertions.assertTrue(inspection.isTruncated());
    }

    @Test
    public void failureTextIsSanitizedAndIncludesExitCode() {
        ToolResult result = ToolResult.failure("Authorization: Bearer sk-leaked rejected");
        result.setDataJson("{\"exitCode\":1}");

        ToolInspection inspection = ToolInspection.inspect(result);

        Assertions.assertFalse(inspection.isOk());
        Assertions.assertEquals("tool failed (exit 1)", inspection.failureText());
        Assertions.assertFalse(inspection.toJson().contains("sk-leaked"));
    }

    @Test
    public void missingResultIsAFailure() {
        ToolInspection inspection = ToolInspection.inspect(null);

        Assertions.assertFalse(inspection.isOk());
        Assertions.assertEquals("tool returned no result", inspection.failureText());
    }
}
