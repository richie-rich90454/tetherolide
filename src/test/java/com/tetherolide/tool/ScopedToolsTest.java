package com.tetherolide.tool;

import com.tetherolide.app.AppState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Scoped native tools use the caller's folder while the global registry stays put. */
public final class ScopedToolsTest {

    @TempDir
    Path temp;

    @Test
    public void scopedToolsWriteAndReadExternalDirectory() throws Exception {
        Path external = Files.createDirectories(this.temp.resolve("external"));
        AppState state = AppState.create(this.temp.resolve("app-data"));
        try {
            ToolRegistry scoped = state.toolsFor(external.toString());
            ToolResult written = scoped.find("write_file").execute(
                "{\"path\":\"scoped.txt\",\"content\":\"external content\"}");
            assertTrue(written.isOk(), written.getError());
            assertEquals("external content", new String(Files.readAllBytes(
                external.resolve("scoped.txt")), StandardCharsets.UTF_8));

            ToolResult read = scoped.find("read_file").execute("{\"path\":\"scoped.txt\"}");
            assertTrue(read.isOk(), read.getError());
            assertEquals("external content", read.getOutput());
            assertFalse(Files.exists(state.getWorkspace().resolve("scoped.txt")));
        } finally {
            state.close();
        }
    }

    @Test
    public void globalRegistryStillTargetsDefaultWorkspace() throws Exception {
        Path external = Files.createDirectories(this.temp.resolve("external"));
        AppState state = AppState.create(this.temp.resolve("app-data"));
        try {
            ToolResult written = state.getTools().find("write_file").execute(
                "{\"path\":\"global.txt\",\"content\":\"default content\"}");
            assertTrue(written.isOk(), written.getError());
            assertTrue(Files.exists(state.getWorkspace().resolve("global.txt")));
            assertFalse(Files.exists(external.resolve("global.txt")));

            ToolRegistry scoped = state.toolsFor(external.toString());
            assertNotSame(state.getTools(), scoped);
            assertNotSame(state.getTools().find("write_file"), scoped.find("write_file"));
        } finally {
            state.close();
        }
    }

    @Test
    public void blankPathUsesDefaultWorkspaceAndInvalidPathFails() throws Exception {
        Path file = Files.write(this.temp.resolve("not-a-directory.txt"),
            "x".getBytes(StandardCharsets.UTF_8));
        AppState state = AppState.create(this.temp.resolve("app-data"));
        try {
            ToolRegistry blank = state.toolsFor("   ");
            assertTrue(blank.find("write_file").execute(
                "{\"path\":\"blank.txt\",\"content\":\"blank\"}").isOk());
            assertTrue(Files.exists(state.getWorkspace().resolve("blank.txt")));

            ToolRegistry missingArgument = state.toolsFor(null);
            assertTrue(missingArgument.find("write_file").execute(
                "{\"path\":\"null.txt\",\"content\":\"null\"}").isOk());
            assertTrue(Files.exists(state.getWorkspace().resolve("null.txt")));

            IllegalArgumentException notDirectory = assertThrows(
                IllegalArgumentException.class, new InvalidWorkspace(state, file.toString()));
            assertTrue(notDirectory.getMessage().contains("not a directory"),
                notDirectory.getMessage());
            assertThrows(IllegalArgumentException.class, new InvalidWorkspace(state,
                this.temp.resolve("missing-directory").toString()));
        } finally {
            state.close();
        }
    }

    private static final class InvalidWorkspace implements Executable {

        private final AppState state;
        private final String path;

        InvalidWorkspace(AppState stateValue, String pathValue) {
            this.state = stateValue;
            this.path = pathValue;
        }

        public void execute() {
            this.state.toolsFor(this.path);
        }
    }
}
