package com.tetherolide.tool;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Terminal tool wiring for environment, working directory and the cancel handle. */
public class TerminalToolOptionsTest {

    @TempDir
    Path workspace;

    private void requireProbe() {
        Assumptions.assumeTrue(ProbeCommand.javaExecutable() != null, "java binary is required");
        Assumptions.assumeTrue(ProbeCommand.classpath() != null, "probe classpath is required");
    }

    private String probeJson(String extraFields, String... probeArguments) {
        List<String> argv = ProbeCommand.argv(probeArguments);
        StringBuilder json = new StringBuilder();
        json.append("{\"executable\":\"").append(Json.escape(argv.get(0))).append('"');
        for (int index = 1; index < argv.size(); index++) {
            json.append(",\"arg").append(index - 1).append("\":\"")
                    .append(Json.escape(argv.get(index))).append('"');
        }
        if (extraFields != null) {
            json.append(',').append(extraFields);
        }
        json.append('}');
        return json.toString();
    }

    @Test
    public void acceptsExtraEnvironmentVariable() {
        requireProbe();
        ToolResult result = new TerminalTool(this.workspace).execute(
                probeJson("\"env0\":\"TETHEROLIDE_X=hello\"", "env", "TETHEROLIDE_X"));
        assertTrue(result.isOk(), result.getError());
        assertTrue(result.getOutput().contains("hello"), result.getOutput());
    }

    @Test
    public void rejectsCredentialEnvironmentVariable() {
        requireProbe();
        ToolResult result = new TerminalTool(this.workspace).execute(
                probeJson("\"env0\":\"GITHUB_TOKEN=x\"", "exit", "0"));
        assertFalse(result.isOk());
        assertTrue(result.getError().contains("credential"), result.getError());
    }

    @Test
    public void rejectsMalformedEnvironmentEntry() {
        requireProbe();
        ToolResult result = new TerminalTool(this.workspace).execute(
                probeJson("\"env0\":\"NOEQUALS\"", "exit", "0"));
        assertFalse(result.isOk());
        assertTrue(result.getError().contains("NAME=VALUE"), result.getError());
    }

    @Test
    public void rejectsWorkingDirectoryOutsideWorkspace() {
        requireProbe();
        ToolResult result = new TerminalTool(this.workspace).execute(
                probeJson("\"cwd\":\"..\"", "exit", "0"));
        assertFalse(result.isOk());
        assertTrue(result.getError().contains("working directory"), result.getError());
    }

    @Test
    public void usesWorkingDirectoryInsideWorkspace() throws Exception {
        requireProbe();
        Path sub = Files.createDirectories(this.workspace.resolve("sub"));
        ToolResult result = new TerminalTool(this.workspace).execute(
                probeJson("\"cwd\":\"sub\"", "cwd"));
        assertTrue(result.isOk(), result.getError());
        assertTrue(result.getOutput().contains(sub.toRealPath().toString()), result.getOutput());
    }

    @Test
    public void startHandleCanBeCancelled() throws Exception {
        requireProbe();
        TerminalTool tool = new TerminalTool(this.workspace);
        CommandExecution execution = tool.start(
                probeJson("\"timeout\":\"60\"", "sleep", "30000"));
        Thread.sleep(500L);
        assertTrue(execution.cancel(), "expected a running process to cancel");
        CommandOutput output = execution.await();
        assertTrue(output.getError().contains("cancelled"), output.getError());
    }
}
