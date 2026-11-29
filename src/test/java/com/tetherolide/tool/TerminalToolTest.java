package com.tetherolide.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real process execution with controlled environment and bounded output. */
public class TerminalToolTest {

    @TempDir
    Path workspace;

    @Test
    public void capturesOutputAndExitCode() {
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        ToolResult result = new TerminalTool(this.workspace).execute(
                "{\"executable\":\"" + Json.escape(java) + "\",\"arg0\":\"-version\",\"timeout\":\"20\"}");
        assertTrue(result.isOk(), result.getError());
        assertTrue(result.getOutput().contains("version"), result.getOutput());
        assertTrue(result.getDataJson().contains("\"exitCode\":0"), result.getDataJson());
    }

    @Test
    public void rejectsShellMetacharacters() {
        ToolResult result = new TerminalTool(this.workspace).execute("{\"command\":\"echo hi; echo bye\"}");
        assertFalse(result.isOk());
    }
}
