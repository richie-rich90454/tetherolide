package com.tetherolide.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real process execution through the allow-list. */
public class ProjectCommandToolTest {

    @TempDir
    Path workspace;

    @Test
    public void runsAllowListedCommand() {
        String java = javaExecutable();
        ToolResult result = new ProjectCommandTool(this.workspace, single("build", java, "-version"))
                .execute("{\"action\":\"build\",\"timeout\":\"30\"}");
        assertTrue(result.isOk(), result.getError());
        assertTrue(result.getOutput().contains("version"), result.getOutput());
        assertTrue(result.getDataJson().contains("\"exitCode\":0"), result.getDataJson());
        assertTrue(result.getDataJson().contains("\"argv\":["), result.getDataJson());
    }

    @Test
    public void reportsNonZeroExitAsFailureWithOutput() {
        String java = javaExecutable();
        ToolResult result = new ProjectCommandTool(this.workspace, single("test", java, "-notARealOption"))
                .execute("{\"action\":\"test\",\"timeout\":\"30\"}");
        assertFalse(result.isOk());
        assertTrue(result.getError().contains("exited with code"), result.getError());
        assertTrue(result.getOutput().length() > 0, "the failing output should be kept");
    }

    @Test
    public void rejectsUnknownActionAndUnavailableCommand() {
        String java = javaExecutable();
        ProjectCommandTool tool = new ProjectCommandTool(this.workspace, single("build", java, "-version"));
        assertFalse(tool.execute("{\"action\":\"deploy\"}").isOk());
        assertFalse(tool.execute("{}").isOk());

        Map<String, List<List<String>>> missing = new HashMap<String, List<List<String>>>();
        List<List<String>> candidates = new ArrayList<List<String>>();
        List<String> candidate = new ArrayList<String>();
        candidate.add("missing/native-binary");
        candidates.add(candidate);
        missing.put("build", candidates);
        ToolResult result = new ProjectCommandTool(this.workspace, missing).execute("{\"action\":\"build\"}");
        assertFalse(result.isOk());
        assertTrue(result.getError().contains("no build command"), result.getError());
    }

    @Test
    public void timesOutALongRunningCommand() throws Exception {
        String java = javaExecutable();
        String source = "public class Sleeper { public static void main(String[] args) throws Exception "
                + "{ Thread.sleep(30000); } }";
        Files.write(this.workspace.resolve("Sleeper.java"), source.getBytes(StandardCharsets.UTF_8));
        ToolResult result = new ProjectCommandTool(this.workspace, single("test", java, "Sleeper.java"))
                .execute("{\"action\":\"test\",\"timeout\":\"1\"}");
        assertFalse(result.isOk());
        assertTrue(result.getError().contains("timed out"), result.getError());
        assertTrue(result.getDataJson().contains("\"timedOut\":true"), result.getDataJson());
    }

    @Test
    public void prefersAWorkspaceWrapperOverABareCommand() throws Exception {
        Files.write(this.workspace.resolve("fake-wrapper"), "x".getBytes(StandardCharsets.UTF_8));
        Map<String, List<List<String>>> allow = new HashMap<String, List<List<String>>>();
        List<List<String>> candidates = new ArrayList<List<String>>();
        List<String> wrapper = new ArrayList<String>();
        wrapper.add("fake-wrapper");
        List<String> bare = new ArrayList<String>();
        bare.add("definitely-missing-binary");
        candidates.add(wrapper);
        candidates.add(bare);
        allow.put("build", candidates);
        // The wrapper is not executable, so the process start fails, proving it was chosen.
        ToolResult result = new ProjectCommandTool(this.workspace, allow).execute("{\"action\":\"build\"}");
        assertFalse(result.isOk());
        assertTrue(result.getDataJson().contains("\"argv\":[\"fake-wrapper\"]"), result.getDataJson());
    }

    private Map<String, List<List<String>>> single(String action, String first, String second) {
        Map<String, List<List<String>>> allow = new HashMap<String, List<List<String>>>();
        List<List<String>> candidates = new ArrayList<List<String>>();
        List<String> command = new ArrayList<String>();
        command.add(first);
        command.add(second);
        candidates.add(command);
        allow.put(action, candidates);
        return allow;
    }

    private String javaExecutable() {
        return Paths.get(System.getProperty("java.home"), "bin", "java").toString();
    }
}
