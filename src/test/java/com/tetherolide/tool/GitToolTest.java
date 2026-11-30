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

/** Git operations against real temporary repositories. */
public class GitToolTest {

    @TempDir
    Path workspace;

    @Test
    public void statusReportsUntrackedFile() throws Exception {
        Assumptions.assumeTrue(gitAvailable(), "git is not installed on this machine");
        assertTrue(runGit(new String[] { "init", "-q" }));
        ToolResult written = new WriteFileTool(this.workspace)
                .execute("{\"path\":\"notes.txt\",\"content\":\"tracked soon\"}");
        assertTrue(written.isOk(), written.getError());

        ToolResult status = new GitTool(this.workspace).execute("{\"action\":\"status\"}");
        assertTrue(status.isOk(), status.getError());
        assertTrue(status.getOutput().contains("notes.txt"), status.getOutput());
        assertTrue(status.getDataJson().contains("\"exitCode\":0"), status.getDataJson());
    }

    @Test
    public void conflictsListsConflictedFileAndStageEntries() throws Exception {
        Assumptions.assumeTrue(gitAvailable(), "git is not installed on this machine");
        initRepository();
        write("conflict.txt", "base\n");
        commit("base content");
        assertTrue(runGit(new String[] { "checkout", "-q", "-b", "other" }));
        write("conflict.txt", "other\n");
        commit("other change");
        assertTrue(runGit(new String[] { "checkout", "-q", "base" }));
        write("conflict.txt", "base modified\n");
        commit("base change");
        assertFalse(runGit(new String[] { "merge", "-q", "--no-commit", "other" }),
                "the merge should conflict");

        ToolResult conflicts = new GitTool(this.workspace).execute("{\"action\":\"conflicts\"}");
        assertTrue(conflicts.isOk(), conflicts.getError());
        assertTrue(conflicts.getOutput().contains("\"path\":\"conflict.txt\""), conflicts.getOutput());
        assertTrue(conflicts.getOutput().contains("\"stage\":2"), conflicts.getOutput());
        assertTrue(conflicts.getOutput().contains("\"stage\":3"), conflicts.getOutput());
        assertTrue(conflicts.getDataJson().contains("\"action\":\"conflicts\""), conflicts.getDataJson());
        assertTrue(conflicts.getDataJson().contains("\"exitCode\":0"), conflicts.getDataJson());
    }

    @Test
    public void conflictsReturnsEmptyListInCleanRepository() throws Exception {
        Assumptions.assumeTrue(gitAvailable(), "git is not installed on this machine");
        initRepository();
        write("clean.txt", "unchanged\n");
        commit("clean content");

        ToolResult conflicts = new GitTool(this.workspace).execute("{\"action\":\"conflicts\"}");
        assertTrue(conflicts.isOk(), conflicts.getError());
        assertTrue(conflicts.getOutput().contains("\"files\":[]"), conflicts.getOutput());
        assertTrue(conflicts.getDataJson().contains("\"fileCount\":0"), conflicts.getDataJson());
    }

    @Test
    public void otherActionsWork() throws Exception {
        Assumptions.assumeTrue(gitAvailable(), "git is not installed on this machine");
        initRepository();
        write("a.txt", "first\n");
        GitTool tool = new GitTool(this.workspace);

        ToolResult add = tool.execute("{\"action\":\"add\",\"path\":\"a.txt\"}");
        assertTrue(add.isOk(), add.getError());
        assertTrue(add.getDataJson().contains("\"exitCode\":0"), add.getDataJson());

        ToolResult commit = tool.execute("{\"action\":\"commit\",\"message\":\"initial\"}");
        assertTrue(commit.isOk(), commit.getError());
        assertTrue(commit.getOutput().contains("initial"), commit.getOutput());

        ToolResult log = tool.execute("{\"action\":\"log\"}");
        assertTrue(log.isOk(), log.getError());
        assertTrue(log.getOutput().contains("initial"), log.getOutput());

        ToolResult branch = tool.execute("{\"action\":\"branch\"}");
        assertTrue(branch.isOk(), branch.getError());
        assertTrue(branch.getOutput().contains("base"), branch.getOutput());

        write("a.txt", "second\n");
        ToolResult diff = tool.execute("{\"action\":\"diff\",\"path\":\"a.txt\"}");
        assertTrue(diff.isOk(), diff.getError());
        assertTrue(diff.getOutput().contains("+second"), diff.getOutput());
    }

    private void initRepository() throws Exception {
        assertTrue(runGit(new String[] { "init", "-q" }));
        assertTrue(runGit(new String[] { "config", "user.name", "Tetherolide Test" }));
        assertTrue(runGit(new String[] { "config", "user.email", "test@example.com" }));
        // why: naming the unborn branch avoids depending on the git default branch name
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
        Process process = startGit(arguments);
        boolean finished = process.waitFor(20L, TimeUnit.SECONDS);
        return finished && process.exitValue() == 0;
    }

    private Process startGit(String[] arguments) throws Exception {
        List<String> command = new ArrayList<String>();
        command.add("git");
        for (int index = 0; index < arguments.length; index++) {
            command.add(arguments[index]);
        }
        return new ProcessBuilder(command).directory(this.workspace.toFile()).start();
    }

}
