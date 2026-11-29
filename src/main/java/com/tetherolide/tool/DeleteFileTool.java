package com.tetherolide.tool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Deletes one file inside the workspace. */
public final class DeleteFileTool extends ToolBase {

    public DeleteFileTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "delete_file";
    }

    public String description() {
        return "Delete a single file inside the workspace.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"}},\"required\":[\"path\"]}";
    }

    public ToolResult execute(String argumentsJson) {
        Arguments arguments;
        try {
            arguments = Arguments.parse(argumentsJson);
        } catch (IOException error) {
            return badArguments(error.getMessage());
        }
        String requested = arguments.require("path");
        if (requested == null) {
            return badArguments("path is required");
        }
        Path target = resolve(requested);
        if (target == null) {
            return ToolResult.failure("path escapes the workspace or contains traversal");
        }
        try {
            if (!Files.isRegularFile(target)) {
                return ToolResult.failure("target is not a regular file");
            }
            Files.delete(target);
            return ToolResult.success("deleted " + relative(target));
        } catch (IOException error) {
            return ToolResult.failure("cannot delete file: " + error.getMessage());
        }
    }
}
