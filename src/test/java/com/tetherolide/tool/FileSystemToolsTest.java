package com.tetherolide.tool;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Round trips and containment checks for the filesystem tools. */
public class FileSystemToolsTest {

    @TempDir
    Path workspace;

    @Test
    public void writeReadReplaceMoveSearchListAndDelete() {
        ToolResult written = new WriteFileTool(this.workspace)
                .execute("{\"path\":\"notes.txt\",\"content\":\"hello world\"}");
        assertTrue(written.isOk(), written.getError());

        ToolResult read = new ReadFileTool(this.workspace).execute("{\"path\":\"notes.txt\"}");
        assertTrue(read.isOk(), read.getError());
        assertEquals("hello world", read.getOutput());

        ToolResult replaced = new ReplaceInFileTool(this.workspace)
                .execute("{\"path\":\"notes.txt\",\"old\":\"world\",\"new\":\"Java\"}");
        assertTrue(replaced.isOk(), replaced.getError());
        assertEquals("hello Java", new ReadFileTool(this.workspace)
                .execute("{\"path\":\"notes.txt\"}").getOutput());

        ToolResult moved = new MoveFileTool(this.workspace)
                .execute("{\"from\":\"notes.txt\",\"to\":\"sub/notes.txt\"}");
        assertTrue(moved.isOk(), moved.getError());
        assertEquals("hello Java", new ReadFileTool(this.workspace)
                .execute("{\"path\":\"sub/notes.txt\"}").getOutput());

        ToolResult listed = new ListDirectoryTool(this.workspace).execute("{}");
        assertTrue(listed.isOk(), listed.getError());
        assertTrue(listed.getOutput().contains("sub/"), listed.getOutput());

        ToolResult searched = new SearchFilesTool(this.workspace).execute("{\"query\":\"hello\"}");
        assertTrue(searched.isOk(), searched.getError());
        assertTrue(searched.getOutput().contains("sub/notes.txt"), searched.getOutput());

        ToolResult deleted = new DeleteFileTool(this.workspace).execute("{\"path\":\"sub/notes.txt\"}");
        assertTrue(deleted.isOk(), deleted.getError());
        assertFalse(new ReadFileTool(this.workspace).execute("{\"path\":\"sub/notes.txt\"}").isOk());
    }

    @Test
    public void rejectsTraversalAndAbsoluteOutsideWorkspace() throws Exception {
        Path outside = this.workspace.getParent().resolve("outside-tool.txt");
        String outsideJson = Json.escape(outside.toString());
        ToolResult write = new WriteFileTool(this.workspace)
                .execute("{\"path\":\"../outside-tool.txt\",\"content\":\"x\"}");
        assertFalse(write.isOk(), write.getOutput());
        ToolResult absolute = new WriteFileTool(this.workspace)
                .execute("{\"path\":\"" + outsideJson + "\",\"content\":\"x\"}");
        assertFalse(absolute.isOk(), absolute.getOutput());
        assertFalse(new ReadFileTool(this.workspace).execute("{\"path\":\"../outside-tool.txt\"}").isOk());
        assertFalse(new DeleteFileTool(this.workspace).execute("{\"path\":\"" + outsideJson + "\"}").isOk());
        assertFalse(Files.exists(outside));
    }

    @Test
    public void rejectsSymlinkEscape() throws Exception {
        Path externalDirectory = Files.createDirectories(this.workspace.getParent().resolve("external-tool"));
        Files.write(externalDirectory.resolve("secret.txt"), "hidden".getBytes(StandardCharsets.UTF_8));
        Path link = this.workspace.resolve("escape-link");
        try {
            Files.createSymbolicLink(link, externalDirectory);
        } catch (Exception error) {
            Assumptions.assumeTrue(false, "symbolic links are not available on this machine");
        }
        assertFalse(new ReadFileTool(this.workspace).execute("{\"path\":\"escape-link/secret.txt\"}").isOk());
        assertFalse(new WriteFileTool(this.workspace)
                .execute("{\"path\":\"escape-link/secret.txt\",\"content\":\"changed\"}").isOk());
        assertEquals("hidden", new String(Files.readAllBytes(externalDirectory.resolve("secret.txt")),
                StandardCharsets.UTF_8));
    }

    @Test
    public void rejectsFinalComponentSymlinkWithoutTouchingOutsideFile() throws Exception {
        Path outside = this.workspace.getParent()
                .resolve("outside-target-" + System.nanoTime() + ".txt");
        Files.write(outside, "outside".getBytes(StandardCharsets.UTF_8));
        Path link = this.workspace.resolve("link.txt");
        try {
            Files.createSymbolicLink(link, outside);
        } catch (Exception error) {
            Assumptions.assumeTrue(false, "symbolic links are not available on this machine");
        }
        try {
            assertFalse(new ReadFileTool(this.workspace)
                    .execute("{\"path\":\"link.txt\"}").isOk());
            assertFalse(new WriteFileTool(this.workspace)
                    .execute("{\"path\":\"link.txt\",\"content\":\"changed\"}").isOk());
            assertFalse(new ReplaceInFileTool(this.workspace)
                    .execute("{\"path\":\"link.txt\",\"old\":\"outside\",\"new\":\"changed\"}").isOk());
            assertFalse(new MoveFileTool(this.workspace)
                    .execute("{\"from\":\"link.txt\",\"to\":\"moved.txt\"}").isOk());
            assertFalse(new DeleteFileTool(this.workspace)
                    .execute("{\"path\":\"link.txt\"}").isOk());
            assertFalse(new ListDirectoryTool(this.workspace)
                    .execute("{\"path\":\"link.txt\"}").isOk());
            assertFalse(new SearchFilesTool(this.workspace)
                    .execute("{\"query\":\"outside\",\"path\":\"link.txt\"}").isOk());

            assertTrue(Files.exists(outside));
            assertEquals("outside", new String(Files.readAllBytes(outside),
                    StandardCharsets.UTF_8));
            assertFalse(Files.exists(this.workspace.resolve("moved.txt")));
        } finally {
            Files.deleteIfExists(outside);
        }
    }
}
