package com.tetherolide.tool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Moves or renames a file inside the workspace. */
public final class MoveFileTool extends ToolBase {

    public MoveFileTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "move_file";
    }

    public String description() {
        return "Move or rename a file inside the workspace.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"from\":{\"type\":\"string\"},"
                + "\"to\":{\"type\":\"string\"}},\"required\":[\"from\",\"to\"]}";
    }

    public ToolResult execute(String argumentsJson) {
        Arguments arguments;
        try {
            arguments = Arguments.parse(argumentsJson);
        } catch (IOException error) {
            return badArguments(error.getMessage());
        }
        String sourceText = arguments.require("from");
        String targetText = arguments.require("to");
        if (sourceText == null || targetText == null) {
            return badArguments("from and to are required");
        }
        Path source = resolve(sourceText);
        Path target = resolve(targetText);
        if (source == null || target == null) {
            return ToolResult.failure("source or target escapes the workspace or contains traversal");
        }
        try {
            if (!Files.exists(source) || Files.isDirectory(source)) {
                return ToolResult.failure("source is not a file");
            }
            if (Files.isDirectory(target)) {
                return ToolResult.failure("target is a directory");
            }
            Files.createDirectories(target.getParent());
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            return ToolResult.success("moved " + relative(source) + " to " + relative(target));
        } catch (IOException error) {
            return ToolResult.failure("cannot move file: " + error.getMessage());
        }
    }
}
