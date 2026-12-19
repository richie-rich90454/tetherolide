package com.tetherolide.tool;

import com.tetherolide.policy.SecurePathAccess;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

/** Lists one directory inside the workspace. */
public final class ListDirectoryTool extends ToolBase {

    private static final int MAX_ENTRIES = 2000;

    public ListDirectoryTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "list_directory";
    }

    public String description() {
        return "List names in a workspace directory; directories end with a slash.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"}},\"required\":[]}";
    }

    public ToolResult execute(String argumentsJson) {
        Arguments arguments;
        try {
            arguments = Arguments.parse(argumentsJson);
        } catch (IOException error) {
            return badArguments(error.getMessage());
        }
        String requested = arguments.get("path");
        if (requested == null || requested.length() == 0) {
            requested = ".";
        }
        try (SecurePathAccess access = openAccess()) {
            Path target = access.resolve(requested);
            if (target == null) {
                return ToolResult.failure("path escapes the workspace or contains traversal");
            }
            if (!access.isDirectory(target)) {
                return ToolResult.failure("target is not a directory");
            }
            List<String> names = access.list(target, MAX_ENTRIES);
            Collections.sort(names);
            StringBuilder output = new StringBuilder();
            for (int index = 0; index < names.size(); index++) {
                if (index > 0) {
                    output.append('\n');
                }
                output.append(names.get(index));
            }
            ToolResult result = ToolResult.success(output.toString());
            result.setDataJson("{\"count\":" + names.size() + "}");
            return result;
        } catch (IOException error) {
            return ToolResult.failure("cannot list directory: " + error.getMessage());
        }
    }
}
