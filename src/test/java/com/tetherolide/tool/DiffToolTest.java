package com.tetherolide.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unified diff output, text comparison and workspace containment. */
public class DiffToolTest {

    @TempDir
    Path workspace;

    @Test
    public void diffsTwoWorkspaceFiles() throws Exception {
        write("before.txt", "one\ntwo\nthree\n");
        write("after.txt", "one\nTWO\nthree\nfour\n");
        ToolResult result = new DiffTool(this.workspace)
                .execute("{\"path\":\"before.txt\",\"other\":\"after.txt\"}");
        assertTrue(result.isOk(), result.getError());
        String output = result.getOutput();
        assertTrue(output.contains("--- a/before.txt"), output);
        assertTrue(output.contains("+++ b/after.txt"), output);
        assertTrue(output.contains("@@ -1,3 +1,4 @@"), output);
        assertTrue(output.contains("-two"), output);
        assertTrue(output.contains("+TWO"), output);
        assertTrue(output.contains("+four"), output);
        assertTrue(result.getDataJson().contains("\"added\":2"), result.getDataJson());
        assertTrue(result.getDataJson().contains("\"removed\":1"), result.getDataJson());
    }

    @Test
    public void identicalFilesProduceOnlyHeaders() throws Exception {
        write("same-a.txt", "alpha\nbeta\n");
        write("same-b.txt", "alpha\nbeta\n");
        ToolResult result = new DiffTool(this.workspace)
                .execute("{\"path\":\"same-a.txt\",\"other\":\"same-b.txt\"}");
        assertTrue(result.isOk(), result.getError());
        assertFalse(result.getOutput().contains("@@"), result.getOutput());
        assertTrue(result.getDataJson().contains("\"added\":0"), result.getDataJson());
    }

    @Test
    public void comparesFileAgainstSuppliedText() throws Exception {
        write("current.txt", "keep\nold value\n");
        ToolResult result = new DiffTool(this.workspace)
                .execute("{\"path\":\"current.txt\",\"text\":\"keep\\nnew value\\n\"}");
        assertTrue(result.isOk(), result.getError());
        assertTrue(result.getOutput().contains("--- a/current.txt"), result.getOutput());
        assertTrue(result.getOutput().contains("+++ b/text"), result.getOutput());
        assertTrue(result.getOutput().contains("-old value"), result.getOutput());
        assertTrue(result.getOutput().contains("+new value"), result.getOutput());
    }

    @Test
    public void rejectsPathsOutsideTheWorkspace() throws Exception {
        write("inside.txt", "inside\n");
        Path outside = this.workspace.getParent().resolve("outside-diff.txt");
        Files.write(outside, "outside\n".getBytes(StandardCharsets.UTF_8));
        assertFalse(new DiffTool(this.workspace)
                .execute("{\"path\":\"../outside-diff.txt\",\"text\":\"x\"}").isOk());
        assertFalse(new DiffTool(this.workspace)
                .execute("{\"path\":\"inside.txt\",\"other\":\"../outside-diff.txt\"}").isOk());
        assertFalse(new DiffTool(this.workspace)
                .execute("{\"path\":\"" + Json.escape(outside.toString()) + "\",\"text\":\"x\"}").isOk());
        assertTrue(Files.exists(outside));
    }

    @Test
    public void rejectsMissingArgumentsAndMissingFiles() throws Exception {
        write("present.txt", "present\n");
        assertFalse(new DiffTool(this.workspace).execute("{}").isOk());
        assertFalse(new DiffTool(this.workspace).execute("{\"path\":\"present.txt\"}").isOk());
        assertFalse(new DiffTool(this.workspace)
                .execute("{\"path\":\"present.txt\",\"other\":\"missing.txt\"}").isOk());
        assertFalse(new DiffTool(this.workspace).execute("{not json").isOk());
    }

    private void write(String name, String content) throws Exception {
        Files.write(this.workspace.resolve(name), content.getBytes(StandardCharsets.UTF_8));
    }
}
