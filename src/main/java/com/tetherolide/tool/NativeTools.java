package com.tetherolide.tool;

import java.nio.file.Path;

/** Registers every native tool for one workspace root. */
public final class NativeTools {

    private NativeTools() {
    }

    public static void registerAll(ToolRegistry registry, Path root) {
        if (registry == null) {
            throw new IllegalArgumentException("registry is required");
        }
        registry.register(new ReadFileTool(root));
        registry.register(new WriteFileTool(root));
        registry.register(new ReplaceInFileTool(root));
        registry.register(new MoveFileTool(root));
        registry.register(new DeleteFileTool(root));
        registry.register(new ListDirectoryTool(root));
        registry.register(new SearchFilesTool(root));
        registry.register(new TerminalTool(root));
        registry.register(new GitTool(root));
        registry.register(new DiffTool(root));
        registry.register(new ProjectCommandTool(root));
        registry.register(new InspectFailuresTool(root));
    }
}
