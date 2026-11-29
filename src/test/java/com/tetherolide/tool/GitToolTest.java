package com.tetherolide.tool;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Git status against a real temporary repository. */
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
