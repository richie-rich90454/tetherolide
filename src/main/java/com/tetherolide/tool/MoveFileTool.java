package com.tetherolide.tool;

import com.tetherolide.policy.SecurePathAccess;

import java.io.IOException;
import java.nio.file.Path;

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
        try (SecurePathAccess access = openAccess()) {
            Path source = access.resolve(sourceText);
            Path target = access.resolve(targetText);
            if (source == null || target == null) {
                return ToolResult.failure("source or target escapes the workspace or contains traversal");
            }
            if (!access.isRegularFile(source)) {
                return ToolResult.failure("source is not a file");
            }
            if (access.isDirectory(target)) {
                return ToolResult.failure("target is a directory");
            }
            access.move(source, target);
            return ToolResult.success("moved " + relative(source) + " to " + relative(target));
        } catch (IOException error) {
            return ToolResult.failure("cannot move file: " + error.getMessage());
        }
    }
}
