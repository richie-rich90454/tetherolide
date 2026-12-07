package com.tetherolide.tool;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Branch creation, switching, show and blame against a real repository. */
public class GitToolBranchesTest {

    @TempDir
    Path workspace;

    @Test
    public void createsSwitchesAndInspectsBranches() throws Exception {
        Assumptions.assumeTrue(gitAvailable(), "git is not installed on this machine");
        initRepository();
        write("file.txt", "base content\n");
        commit("base commit");

        GitTool tool = new GitTool(this.workspace);
        ToolResult created = tool.execute("{\"action\":\"branch-create\",\"name\":\"feature\"}");
        assertTrue(created.isOk(), created.getError());

        ToolResult listed = tool.execute("{\"action\":\"branch\"}");
        assertTrue(listed.isOk(), listed.getError());
        assertTrue(listed.getOutput().contains("feature"), listed.getOutput());

        ToolResult switched = tool.execute("{\"action\":\"switch\",\"name\":\"feature\"}");
        assertTrue(switched.isOk(), switched.getError());

        ToolResult checkout = tool.execute("{\"action\":\"checkout\",\"name\":\"base\"}");
        assertTrue(checkout.isOk(), checkout.getError());

        ToolResult show = tool.execute("{\"action\":\"show\",\"ref\":\"HEAD\"}");
        assertTrue(show.isOk(), show.getError());
        assertTrue(show.getOutput().contains("base content"), show.getOutput());

        ToolResult blame = tool.execute("{\"action\":\"blame\",\"path\":\"file.txt\"}");
        assertTrue(blame.isOk(), blame.getError());
        assertTrue(blame.getOutput().contains("base content"), blame.getOutput());
    }

    @Test
    public void rejectsUnsafeNamesAndOutsidePaths() throws Exception {
        Assumptions.assumeTrue(gitAvailable(), "git is not installed on this machine");
        initRepository();
        write("file.txt", "content\n");
        commit("initial");

        GitTool tool = new GitTool(this.workspace);
        assertFalse(tool.execute("{\"action\":\"branch-create\",\"name\":\"-D\"}").isOk());
        assertFalse(tool.execute("{\"action\":\"checkout\",\"name\":\"--orphan\"}").isOk());
        assertFalse(tool.execute("{\"action\":\"show\",\"ref\":\"--help\"}").isOk());
        assertFalse(tool.execute("{\"action\":\"blame\",\"path\":\"../outside.txt\"}").isOk());
        assertFalse(tool.execute("{\"action\":\"branch-create\"}").isOk());
    }

    private void initRepository() throws Exception {
        assertTrue(runGit(new String[] { "init", "-q" }));
        assertTrue(runGit(new String[] { "config", "user.name", "Tetherolide Test" }));
        assertTrue(runGit(new String[] { "config", "user.email", "test@example.com" }));
        assertTrue(runGit(new String[] { "checkout", "-q", "-b", "base" }));
    }

    private void commit(String message) throws Exception {
        assertTrue(runGit(new String[] { "add", "-A" }));
        assertTrue(runGit(new String[] { "commit", "-q", "-m", message }));
    }

    private void write(String name, String content) throws Exception {
        Files.write(this.workspace.resolve(name), content.getBytes(StandardCharsets.UTF_8));
    }

    private boolean gitAvailable() {
        try {
            Process process = new ProcessBuilder("git", "--version").start();
            return process.waitFor(10L, TimeUnit.SECONDS);
        } catch (Exception error) {
            return false;
        }
    }

    private boolean runGit(String[] arguments) throws Exception {
        List<String> command = new ArrayList<String>();
        command.add("git");
        for (int index = 0; index < arguments.length; index++) {
            command.add(arguments[index]);
        }
        Process process = new ProcessBuilder(command).directory(this.workspace.toFile()).start();
        boolean finished = process.waitFor(20L, TimeUnit.SECONDS);
        return finished && process.exitValue() == 0;
    }
}
