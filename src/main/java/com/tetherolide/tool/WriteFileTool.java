package com.tetherolide.tool;

import com.tetherolide.policy.SecurePathAccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Creates or atomically replaces a text file inside the workspace. */
public final class WriteFileTool extends ToolBase {

    public WriteFileTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "write_file";
    }

    public String description() {
        return "Create or replace a UTF-8 text file inside the workspace.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"},"
                + "\"content\":{\"type\":\"string\"}},\"required\":[\"path\",\"content\"]}";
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
        String content = arguments.get("content");
        if (content == null) {
            content = "";
        }
        try (SecurePathAccess access = openAccess()) {
            Path target = access.resolve(requested);
            if (target == null) {
                return ToolResult.failure("path escapes the workspace or contains traversal");
            }
            if (access.isDirectory(target)) {
                return ToolResult.failure("target is a directory");
            }
            access.writeAtomic(target, content.getBytes(StandardCharsets.UTF_8));
            ToolResult result = ToolResult.success("wrote " + relative(target));
            result.setDataJson("{\"bytes\":" + content.getBytes(StandardCharsets.UTF_8).length + "}");
            return result;
        } catch (IOException error) {
            return ToolResult.failure("cannot write file: " + error.getMessage());
        }
    }
}
