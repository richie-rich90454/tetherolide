package com.tetherolide.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Deterministic extraction of compiler errors and test failures. */
public class InspectFailuresToolTest {

    @TempDir
    Path workspace;

    @Test
    public void extractsErrorsAndFailuresFromText() {
        String log = "Compiling sources\n"
                + "src/main/java/Foo.java:12: error: cannot find symbol\n"
                + "[ERROR] /home/user/Bar.java:[34,5] incompatible types\n"
                + "src/app.ts(7,9): error TS2322: Type 'string' is not assignable to type 'number'.\n"
                + "FooTest > shouldWork() FAILED\n"
                + "[ERROR]   FooTest.shouldWork:42 expected: <1> but was: <2>\n"
                + "FAILED tests/test_x.py::test_y - AssertionError: nope\n"
                + "BUILD FAILURE\n";
        ToolResult result = new InspectFailuresTool(this.workspace)
                .execute("{\"log\":\"" + Json.escape(log) + "\"}");
        assertTrue(result.isOk(), result.getError());
        String output = result.getOutput();
        assertTrue(output.contains("src/main/java/Foo.java:12: error: cannot find symbol"), output);
        assertTrue(output.contains("Bar.java:34:5: error: incompatible types"), output);
        assertTrue(output.contains("src/app.ts:7:9: error: Type 'string'"), output);
        assertTrue(output.contains("FooTest#shouldWork(): test: test failed"), output);
        assertTrue(output.contains("FooTest#shouldWork:42: test: expected"), output);
        assertTrue(output.contains("tests/test_x.py: test: AssertionError: nope"), output);
        assertTrue(result.getDataJson().contains("\"findings\":6"), result.getDataJson());
        assertTrue(result.getDataJson().contains("\"errors\":3"), result.getDataJson());
        assertTrue(result.getDataJson().contains("\"testFailures\":3"), result.getDataJson());
    }

    @Test
    public void readsLogFileAndRejectsEscape() throws Exception {
        Files.write(this.workspace.resolve("build.log"),
                "Example.java:3: error: bad\n".getBytes(StandardCharsets.UTF_8));
        ToolResult result = new InspectFailuresTool(this.workspace).execute("{\"path\":\"build.log\"}");
        assertTrue(result.isOk(), result.getError());
        assertTrue(result.getOutput().contains("Example.java:3: error: bad"), result.getOutput());
        assertFalse(new InspectFailuresTool(this.workspace).execute("{\"path\":\"../outside.log\"}").isOk());
    }

    @Test
    public void returnsEmptyMessageWhenNothingMatchesAndRejectsMissingInput() {
        ToolResult result = new InspectFailuresTool(this.workspace).execute("{\"log\":\"all good\\n\"}");
        assertTrue(result.isOk(), result.getError());
        assertTrue(result.getOutput().contains("no compiler errors"), result.getOutput());
        assertTrue(result.getDataJson().contains("\"findings\":0"), result.getDataJson());
        assertFalse(new InspectFailuresTool(this.workspace).execute("{}").isOk());
    }
}
