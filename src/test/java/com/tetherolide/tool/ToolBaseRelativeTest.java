package com.tetherolide.tool;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Labels must be stable when the workspace is reached through an aliased path. */
public final class ToolBaseRelativeTest {

    @TempDir
    Path directory;

    @Test
    public void relativeResolvesTheWorkspaceAlias() throws Exception {
        Path real = Files.createDirectories(this.directory.resolve("real"));
        Path file = Files.write(real.resolve("note.txt"), "x".getBytes(StandardCharsets.UTF_8));
        Path alias = this.directory.resolve("alias");
        try {
            Files.createSymbolicLink(alias, real);
        } catch (IOException error) {
            Assumptions.assumeTrue(false, "symbolic links are unavailable: " + error.getMessage());
            return;
        }
        ProbeTool tool = new ProbeTool(alias);
        Assertions.assertEquals("note.txt", tool.label(file));
    }

    private static final class ProbeTool extends ToolBase {

        ProbeTool(Path workspace) {
            super(workspace);
        }

        String label(Path target) {
            return relative(target);
        }

        public String name() {
            return "probe";
        }

        public String description() {
            return "probe";
        }

        public String inputSchemaJson() {
            return "{}";
        }

        public ToolResult execute(String argumentsJson) {
            return ToolResult.success("");
        }
    }
}
