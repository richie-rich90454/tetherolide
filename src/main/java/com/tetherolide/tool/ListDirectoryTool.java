package com.tetherolide.tool;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
        Path target = resolve(requested);
        if (target == null) {
            return ToolResult.failure("path escapes the workspace or contains traversal");
        }
        if (!Files.isDirectory(target)) {
            return ToolResult.failure("target is not a directory");
        }
        List<String> names = new ArrayList<String>();
        DirectoryStream<Path> stream = null;
        try {
            stream = Files.newDirectoryStream(target);
            for (Path entry : stream) {
                if (names.size() >= MAX_ENTRIES) {
                    break;
                }
                String text = entry.getFileName().toString();
                if (Files.isDirectory(entry)) {
                    text = text + "/";
                }
                names.add(text);
            }
        } catch (IOException error) {
            return ToolResult.failure("cannot list directory: " + error.getMessage());
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                    // why: close is best effort after a read failure
                }
            }
        }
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
    }
}
