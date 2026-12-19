package com.tetherolide.tool;

import com.tetherolide.policy.SecurePathAccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Reads a text file inside the workspace. */
public final class ReadFileTool extends ToolBase {

    private static final long MAX_BYTES = 4L * 1024L * 1024L;

    public ReadFileTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "read_file";
    }

    public String description() {
        return "Read a UTF-8 text file inside the workspace.";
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
        try (SecurePathAccess access = openAccess()) {
            Path target = access.resolve(requested);
            if (target == null) {
                return ToolResult.failure("path escapes the workspace or contains traversal");
            }
            if (!access.isRegularFile(target)) {
                return ToolResult.failure("target is not a regular file");
            }
            long size = access.size(target);
            if (size > MAX_BYTES) {
                return ToolResult.failure("file exceeds the " + MAX_BYTES + " byte read limit");
            }
            String content = new String(access.readAll(target, MAX_BYTES), StandardCharsets.UTF_8);
            ToolResult result = ToolResult.success(content);
            result.setDataJson("{\"bytes\":" + size + "}");
            return result;
        } catch (IOException error) {
            return ToolResult.failure("cannot read file: " + error.getMessage());
        }
    }
}
