package com.tetherolide.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Registry lookup, sort order and argument parsing failures. */
public class ToolRegistryTest {

    @TempDir
    Path workspace;

    @Test
    public void lookupIsByNameAndListingIsSorted() {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        Tool read = new ReadFileTool(this.workspace);
        Tool write = new WriteFileTool(this.workspace);
        Tool git = new GitTool(this.workspace);
        registry.register(read);
        registry.register(write);
        registry.register(git);
        assertSame(read, registry.find("read_file"));
        assertNull(registry.find("missing"));
        List<Tool> all = registry.all();
        assertEquals(3, all.size());
        assertEquals("git", all.get(0).name());
        assertEquals("read_file", all.get(1).name());
        assertEquals("write_file", all.get(2).name());
    }

    @Test
    public void malformedArgumentsAreRejected() throws Exception {
        assertThrows(IOException.class, new MalformedJson());
        Arguments arguments = Arguments.parse("{\"path\":\"a.txt\",\"count\":\"2\"}");
        assertEquals("a.txt", arguments.require("path"));
        assertEquals(2, arguments.integer("count", 0, 10));
    }

    private static final class MalformedJson implements Executable {
        public void execute() throws Throwable {
            Arguments.parse("{");
        }
    }
}
