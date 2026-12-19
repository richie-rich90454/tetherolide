package com.tetherolide.tool;

import com.tetherolide.policy.SecurePathAccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Literal text replacement in a workspace file. */
public final class ReplaceInFileTool extends ToolBase {

    private static final long MAX_BYTES = 8L * 1024L * 1024L;

    public ReplaceInFileTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "replace_in_file";
    }

    public String description() {
        return "Replace literal text in a UTF-8 file inside the workspace.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"},"
                + "\"old\":{\"type\":\"string\"},\"new\":{\"type\":\"string\"},"
                + "\"all\":{\"type\":\"string\"}},\"required\":[\"path\",\"old\",\"new\"]}";
    }

    public ToolResult execute(String argumentsJson) {
        Arguments arguments;
        try {
            arguments = Arguments.parse(argumentsJson);
        } catch (IOException error) {
            return badArguments(error.getMessage());
        }
        String requested = arguments.require("path");
        String from = first(arguments, "old", "from", "search");
        String to = first(arguments, "new", "to", "replacement");
        if (requested == null || from == null || to == null) {
            return badArguments("path, old and new are required");
        }
        try (SecurePathAccess access = openAccess()) {
            Path target = access.resolve(requested);
            if (target == null) {
                return ToolResult.failure("path escapes the workspace or contains traversal");
            }
            if (!access.isRegularFile(target) || access.size(target) > MAX_BYTES) {
                return ToolResult.failure("target is not a regular file within the size limit");
            }
            String source = new String(access.readAll(target, MAX_BYTES), StandardCharsets.UTF_8);
            String updated;
            int replacements;
            String allValue = arguments.get("all");
            if (allValue != null && allValue.equalsIgnoreCase("false")) {
                int position = source.indexOf(from);
                if (position < 0) {
                    return ToolResult.failure("text to replace was not found");
                }
                updated = source.substring(0, position) + to + source.substring(position + from.length());
                replacements = 1;
            } else {
                replacements = count(source, from);
                if (replacements == 0) {
                    return ToolResult.failure("text to replace was not found");
                }
                updated = source.replace(from, to);
            }
            access.writeAtomic(target, updated.getBytes(StandardCharsets.UTF_8));
            ToolResult result = ToolResult.success("replaced " + replacements + " occurrence(s) in "
                    + relative(target));
            result.setDataJson("{\"replacements\":" + replacements + "}");
            return result;
        } catch (IOException error) {
            return ToolResult.failure("cannot replace text: " + error.getMessage());
        }
    }

    private String first(Arguments arguments, String first, String second, String third) {
        String[] names = new String[] { first, second, third };
        for (int index = 0; index < names.length; index++) {
            String value = arguments.get(names[index]);
            if (value != null && value.length() > 0) {
                return value;
            }
        }
        return null; // why: no candidate value matched
    }

    private int count(String source, String needle) {
        int total = 0;
        int position = source.indexOf(needle);
        while (position >= 0) {
            total++;
            position = source.indexOf(needle, position + needle.length());
        }
        return total;
    }
}
