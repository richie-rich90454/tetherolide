package com.tetherolide.tool;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Runs read-only and mutating Git operations through explicit argv. */
public final class GitTool extends ToolBase {

    public GitTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "git";
    }

    public String description() {
        return "Run status, diff, log, branch, add or commit in the workspace repository.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\"},"
                + "\"path\":{\"type\":\"string\"},\"paths\":{\"type\":\"string\"},"
                + "\"message\":{\"type\":\"string\"},\"timeout\":{\"type\":\"string\"}},"
                + "\"required\":[\"action\"]}";
    }

    public ToolResult execute(String argumentsJson) {
        Arguments arguments;
        try {
            arguments = Arguments.parse(argumentsJson);
        } catch (IOException error) {
            return badArguments(error.getMessage());
        }
        String action = arguments.require("action");
        if (action == null) {
            action = arguments.require("command");
        }
        if (action == null) {
            return badArguments("action is required");
        }
        action = action.toLowerCase();
        List<String> argv = new ArrayList<String>();
        argv.add("git");
        String pathArgument = pathArgument(arguments);
        if (pathArgument == null && arguments.get("path") != null && arguments.get("path").length() > 0) {
            return ToolResult.failure("path escapes the workspace or contains traversal");
        }

        if (action.equals("status")) {
            argv.add("status");
            argv.add("--porcelain");
            appendPath(argv, pathArgument);
        } else if (action.equals("diff")) {
            argv.add("diff");
            appendPath(argv, pathArgument);
        } else if (action.equals("log")) {
            argv.add("log");
            argv.add("--oneline");
            argv.add("-n");
            argv.add("20");
        } else if (action.equals("branch")) {
            argv.add("branch");
            argv.add("--list");
        } else if (action.equals("add")) {
            argv.add("add");
            argv.add("--");
            List<String> paths = pathList(arguments, pathArgument);
            if (paths.isEmpty()) {
                return badArguments("add requires path or paths");
            }
            argv.addAll(paths);
        } else if (action.equals("commit")) {
            String message = arguments.require("message");
            if (message == null) {
                message = arguments.require("m");
            }
            if (message == null) {
                return badArguments("commit requires a message");
            }
            argv.add("commit");
            argv.add("-m");
            argv.add(message);
        } else {
            return badArguments("unsupported git action: " + action);
        }

        int timeout = arguments.integer("timeout", 30, 120);
        CommandOutput output = CommandRunner.run(this.workspace, argv, timeout);
        return result(output, action, timeout);
    }

    private String pathArgument(Arguments arguments) {
        String requested = arguments.get("path");
        if (requested == null || requested.length() == 0) {
            return null;
        }
        Path resolved = resolve(requested);
        if (resolved == null) {
            return null;
        }
        return relative(resolved);
    }

    private List<String> pathList(Arguments arguments, String pathArgument) {
        List<String> result = new ArrayList<String>();
        if (pathArgument != null) {
            result.add(pathArgument);
        }
        String paths = arguments.get("paths");
        if (paths != null && paths.length() > 0) {
            String[] parts = paths.split(",");
            for (int index = 0; index < parts.length; index++) {
                String part = parts[index].trim();
                if (part.length() == 0) {
                    continue;
                }
                Path resolved = resolve(part);
                if (resolved == null) {
                    return new ArrayList<String>();
                }
                result.add(relative(resolved));
            }
        }
        return result;
    }

    private void appendPath(List<String> argv, String pathArgument) {
        if (pathArgument != null) {
            argv.add("--");
            argv.add(pathArgument);
        }
    }

    private ToolResult result(CommandOutput output, String action, int timeout) {
        String data = "{\"action\":\"" + Json.escape(action) + "\",\"exitCode\":"
                + output.getExitCode() + ",\"timedOut\":" + output.isTimedOut()
                + ",\"truncated\":" + output.isTruncated() + "}";
        if (output.getError().length() > 0) {
            ToolResult failure = ToolResult.failure(output.getError());
            failure.setDataJson(data);
            return failure;
        }
        if (output.isTimedOut()) {
            ToolResult failure = ToolResult.failure("git " + action + " timed out after " + timeout + " seconds");
            failure.setDataJson(data);
            return failure;
        }
        ToolResult success = ToolResult.success(output.getOutput());
        success.setDataJson(data);
        return success;
    }
}
