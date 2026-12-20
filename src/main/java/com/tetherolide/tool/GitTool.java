package com.tetherolide.tool;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Runs read-only and mutating Git operations through explicit argv. */
public final class GitTool extends ToolBase {

    private static final int MAX_CONFLICT_FILES = 50;
    private static final int MAX_STAGE_ENTRIES = 200;

    public GitTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "git";
    }

    public String description() {
        return "Run status, diff, log, branch, conflicts, add, commit, branch-create, "
                + "checkout, switch, show or blame in the workspace repository.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\"},"
                + "\"path\":{\"type\":\"string\"},\"paths\":{\"type\":\"string\"},"
                + "\"message\":{\"type\":\"string\"},\"name\":{\"type\":\"string\"},"
                + "\"ref\":{\"type\":\"string\"},\"timeout\":{\"type\":\"string\"}},"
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
        ToolResult problem = appendAction(argv, action, arguments, pathArgument);
        if (problem != null) {
            return problem;
        }

        int timeout = arguments.integer("timeout", 30, 120);
        CommandOutput output = CommandRunner.run(this.workspace, argv, timeout);
        if (action.equals("conflicts")) {
            return conflictsResult(output, timeout);
        }
        return result(output, action, timeout);
    }

    private ToolResult appendAction(List<String> argv, String action, Arguments arguments,
            String pathArgument) {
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
        } else if (action.equals("conflicts")) {
            argv.add("diff");
            argv.add("--name-only");
            argv.add("--diff-filter=U");
        } else if (action.equals("add")) {
            return appendAdd(argv, arguments, pathArgument);
        } else if (action.equals("commit")) {
            return appendCommit(argv, arguments);
        } else if (isBranchCreate(action)) {
            return appendBranchCreate(argv, arguments);
        } else if (action.equals("checkout") || action.equals("switch")) {
            return appendCheckout(argv, action, arguments);
        } else if (action.equals("show")) {
            return appendShow(argv, arguments);
        } else if (action.equals("blame")) {
            return appendBlame(argv, pathArgument);
        } else {
            return badArguments("unsupported git action: " + action);
        }
        return null; // why: the action already filled argv
    }

    private boolean isBranchCreate(String action) {
        return action.equals("branch-create") || action.equals("branch_create")
                || action.equals("create-branch");
    }

    private ToolResult appendAdd(List<String> argv, Arguments arguments, String pathArgument) {
        argv.add("add");
        argv.add("--");
        List<String> paths = pathList(arguments, pathArgument);
        if (paths.isEmpty()) {
            return badArguments("add requires path or paths");
        }
        argv.addAll(paths);
        return null; // why: argv is built and null means success
    }

    private ToolResult appendCommit(List<String> argv, Arguments arguments) {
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
        return null; // why: argv is built and null means success
    }

    private ToolResult appendBranchCreate(List<String> argv, Arguments arguments) {
        String name = refArgument(arguments);
        if (name == null) {
            return badArguments("branch-create requires name");
        }
        if (!isSafeRef(name)) {
            return ToolResult.failure("unsafe branch name");
        }
        argv.add("branch");
        argv.add(name);
        return null; // why: argv is built and null means success
    }

    private ToolResult appendCheckout(List<String> argv, String action, Arguments arguments) {
        String name = refArgument(arguments);
        if (name == null) {
            return badArguments(action + " requires name");
        }
        if (!isSafeRef(name)) {
            return ToolResult.failure("unsafe branch name");
        }
        argv.add(action.equals("switch") ? "switch" : "checkout");
        argv.add(name);
        return null; // why: argv is built and null means success
    }

    private ToolResult appendShow(List<String> argv, Arguments arguments) {
        String ref = arguments.require("ref");
        if (ref == null) {
            ref = "HEAD";
        }
        if (!isSafeRef(ref)) {
            return ToolResult.failure("unsafe revision");
        }
        argv.add("show");
        argv.add("--no-color");
        argv.add(ref);
        return null; // why: argv is built and null means success
    }

    private ToolResult appendBlame(List<String> argv, String pathArgument) {
        if (pathArgument == null) {
            return badArguments("blame requires path");
        }
        argv.add("blame");
        argv.add("--");
        argv.add(pathArgument);
        return null; // why: argv is built and null means success
    }

    private ToolResult conflictsResult(CommandOutput output, int timeout) {
        if (output.getError().length() > 0 || output.isTimedOut()) {
            return result(output, "conflicts", timeout);
        }
        if (output.getExitCode() != 0) {
            ToolResult failure = ToolResult.failure(output.getOutput().trim());
            failure.setDataJson(conflictsData(output, 0, 0, output.isTruncated()));
            return failure;
        }

        StringBuilder files = new StringBuilder();
        int fileCount = 0;
        int stageCount = 0;
        boolean truncated = output.isTruncated();
        String[] lines = output.getOutput().split("\n");
        for (int index = 0; index < lines.length; index++) {
            String name = lines[index].trim();
            if (name.length() == 0) {
                continue;
            }
            if (fileCount >= MAX_CONFLICT_FILES || stageCount >= MAX_STAGE_ENTRIES) {
                truncated = true;
                break;
            }
            Path resolved = resolve(name);
            if (resolved == null) {
                // why: a path outside the workspace is not reported as a conflict
                truncated = true;
                continue;
            }
            String file = repositoryPath(resolved);
            CommandOutput stageOutput = CommandRunner.run(this.workspace, stageArgv(file), timeout);
            if (stageOutput.getError().length() > 0 || stageOutput.isTimedOut()
                    || stageOutput.getExitCode() != 0) {
                ToolResult failure = result(stageOutput, "conflicts", timeout);
                failure.setDataJson(conflictsData(output, fileCount, stageCount, true));
                return failure;
            }
            StageEntries entries = stageEntries(stageOutput, stageCount);
            stageCount = entries.total;
            truncated = truncated || entries.truncated;
            appendFileEntry(files, file, entries.text);
            fileCount++;
        }

        String data = "{\"action\":\"conflicts\",\"truncated\":" + truncated
                + ",\"files\":[" + files + "]}";
        ToolResult success = ToolResult.success(data);
        success.setDataJson(conflictsData(output, fileCount, stageCount, truncated));
        return success;
    }

    private void appendFileEntry(StringBuilder files, String file, String entries) {
        if (files.length() > 0) {
            files.append(',');
        }
        files.append("{\"path\":\"").append(Json.escape(file))
                .append("\",\"stages\":[").append(entries).append("]}");
    }

    private StageEntries stageEntries(CommandOutput stageOutput, int stageCount) {
        StringBuilder entries = new StringBuilder();
        int entriesAdded = 0;
        int total = stageCount;
        boolean truncated = false;
        String[] stageLines = stageOutput.getOutput().split("\n");
        for (int stageIndex = 0; stageIndex < stageLines.length; stageIndex++) {
            String line = stageLines[stageIndex].trim();
            if (line.length() == 0) {
                continue;
            }
            int tab = line.indexOf('\t');
            if (tab < 0) {
                continue;
            }
            String[] fields = line.substring(0, tab).trim().split(" +");
            if (fields.length < 3) {
                continue;
            }
            int stage;
            try {
                stage = Integer.parseInt(fields[2]);
            } catch (NumberFormatException error) {
                continue;
            }
            if (total >= MAX_STAGE_ENTRIES) {
                truncated = true;
                break;
            }
            if (entriesAdded > 0) {
                entries.append(',');
            }
            entries.append("{\"stage\":").append(stage)
                    .append(",\"mode\":\"").append(Json.escape(fields[0])).append('"')
                    .append(",\"object\":\"").append(Json.escape(fields[1])).append("\"}");
            entriesAdded++;
            total++;
        }
        if (stageOutput.isTruncated()) {
            truncated = true;
        }
        return new StageEntries(entries.toString(), total, truncated);
    }

    /** Parsed ls-files -u output for one conflicted file. */
    private static final class StageEntries {

        private final String text;
        private final int total;
        private final boolean truncated;

        private StageEntries(String textValue, int totalValue, boolean truncatedValue) {
            this.text = textValue;
            this.total = totalValue;
            this.truncated = truncatedValue;
        }
    }

    private List<String> stageArgv(String file) {
        List<String> argv = new ArrayList<String>();
        argv.add("git");
        argv.add("ls-files");
        argv.add("-u");
        argv.add("--");
        argv.add(file);
        return argv;
    }

    private String conflictsData(CommandOutput output, int fileCount, int stageCount, boolean truncated) {
        return "{\"action\":\"conflicts\",\"exitCode\":" + output.getExitCode()
                + ",\"timedOut\":" + output.isTimedOut() + ",\"truncated\":" + truncated
                + ",\"fileCount\":" + fileCount + ",\"stageCount\":" + stageCount + "}";
    }

    private String pathArgument(Arguments arguments) {
        String requested = arguments.get("path");
        if (requested == null || requested.length() == 0) {
            return null; // why: no path was requested
        }
        Path resolved = resolve(requested);
        if (resolved == null) {
            return null; // why: the path is outside the workspace
        }
        return repositoryPath(resolved);
    }

    private String refArgument(Arguments arguments) {
        String name = arguments.require("name");
        if (name == null) {
            name = arguments.require("branch");
        }
        return name;
    }

    /**
     * Rejects option-looking and structurally invalid ref names so a branch or
     * revision argument can never turn into extra git options.
     */
    private boolean isSafeRef(String value) {
        if (value.length() == 0 || value.length() > 255) {
            return false;
        }
        if (value.charAt(0) == '-') {
            return false;
        }
        if (hasUnsafeSeparator(value)) {
            return false;
        }
        return hasOnlySafeChars(value);
    }

    private static boolean hasUnsafeSeparator(String value) {
        if (value.indexOf("..") >= 0 || value.indexOf("@{") >= 0) {
            return true;
        }
        return value.endsWith(".") || value.endsWith("/") || value.endsWith(".lock");
    }

    private static boolean hasOnlySafeChars(String value) {
        for (int index = 0; index < value.length(); index++) {
            if (isUnsafeRefChar(value.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isUnsafeRefChar(char current) {
        return current <= ' ' || current == '~' || current == '^' || current == ':'
                || current == '?' || current == '*' || current == '['
                || current == '\\' || current == 127;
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
                result.add(repositoryPath(resolved));
            }
        }
        return result;
    }

    /** git compares path prefixes textually, so paths must be relative to the real workspace. */
    private String repositoryPath(Path resolved) {
        try {
            return this.workspace.toRealPath().relativize(resolved).toString()
                .replace('\\', '/');
        } catch (IOException error) {
            return relative(resolved);
        }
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

