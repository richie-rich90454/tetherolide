package com.tetherolide.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** NativeTools registers every native tool with real instances. */
public class NativeToolsTest {

    @TempDir
    Path workspace;

    @Test
    public void registersEveryNativeTool() {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        NativeTools.registerAll(registry, this.workspace);
        String[] names = { "read_file", "write_file", "replace_in_file", "move_file",
                "delete_file", "list_directory", "search_files", "run_command", "git",
                "diff", "project_command", "inspect_failures" };
        for (int index = 0; index < names.length; index++) {
            assertNotNull(registry.find(names[index]), names[index]);
        }
        assertEquals(names.length, registry.all().size());
    }
}
