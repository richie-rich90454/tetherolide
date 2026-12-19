package com.tetherolide.tool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Runs one allow-listed project command (build, test, lint) with explicit argv. */
public final class ProjectCommandTool extends ToolBase {

    private static final int DEFAULT_TIMEOUT = 120;
    private static final int MAX_TIMEOUT = 600;

    private final Map<String, List<List<String>>> allowList;

    public ProjectCommandTool(Path workspace) {
        this(workspace, defaultAllowList());
    }

    ProjectCommandTool(Path workspace, Map<String, List<List<String>>> allowListValue) {
        super(workspace);
        if (allowListValue == null) {
            throw new IllegalArgumentException("allow list is required");
        }
        this.allowList = allowListValue;
    }

    public String name() {
        return "project_command";
    }

    public String description() {
        return "Run the project's build, test or lint command from a fixed allow-list.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\"},"
                + "\"timeout\":{\"type\":\"string\"}},\"required\":[\"action\"]}";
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
            return badArguments("action is required");
        }
        action = action.toLowerCase(Locale.ROOT);
        List<List<String>> candidates = this.allowList.get(action);
        if (candidates == null || candidates.isEmpty()) {
            return badArguments("unsupported project action: " + action);
        }
        List<String> argv = choose(candidates);
        if (argv == null) {
            return ToolResult.failure("no " + action + " command is available in this project");
        }
        int timeout = arguments.integer("timeout", DEFAULT_TIMEOUT, MAX_TIMEOUT);
        CommandOutput output = CommandRunner.run(this.workspace, argv, timeout);
        return result(output, action, timeout, argv);
    }

    /** Prefers a wrapper that exists in the workspace, then an absolute tool path, then PATH. */
    private List<String> choose(List<List<String>> candidates) {
        List<String> workspaceMatch = firstWorkspaceCandidate(candidates);
        if (workspaceMatch != null) {
            return workspaceMatch;
        }
        List<String> absoluteMatch = firstAbsoluteCandidate(candidates);
        if (absoluteMatch != null) {
            return absoluteMatch;
        }
        return firstBareCandidate(candidates);
    }

    private List<String> firstWorkspaceCandidate(List<List<String>> candidates) {
        for (int index = 0; index < candidates.size(); index++) {
            List<String> candidate = candidates.get(index);
            if (candidate == null || candidate.isEmpty()) {
                continue;
            }
            Path target = this.workspace.resolve(candidate.get(0)).normalize();
            if (target.startsWith(this.workspace) && Files.isRegularFile(target)) {
                return candidate;
            }
        }
        // why: null tells choose to try the next resolution strategy
        return null;
    }

    private List<String> firstAbsoluteCandidate(List<List<String>> candidates) {
        for (int index = 0; index < candidates.size(); index++) {
            List<String> candidate = candidates.get(index);
            if (candidate == null || candidate.isEmpty()) {
                continue;
            }
            Path target = Paths.get(candidate.get(0));
            if (target.isAbsolute() && executableExists(target)) {
                return candidate;
            }
        }
        // why: null tells choose to try the next resolution strategy
        return null;
    }

    private List<String> firstBareCandidate(List<List<String>> candidates) {
        for (int index = 0; index < candidates.size(); index++) {
            List<String> candidate = candidates.get(index);
            if (candidate == null || candidate.isEmpty()) {
                continue;
            }
            String executable = candidate.get(0);
            if (executable.indexOf('/') < 0 && executable.indexOf('\\') < 0) {
                return candidate;
            }
        }
        // why: null means no candidate resolved, which callers treat as "no command"
        return null;
    }

    /** Windows resolves a bare executable name by appending ".exe", so check both. */
    private boolean executableExists(Path target) {
        if (Files.isRegularFile(target)) {
            return true;
        }
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).indexOf("win") >= 0) {
            Path withExe = target.resolveSibling(target.getFileName().toString() + ".exe");
            return Files.isRegularFile(withExe);
        }
        return false;
    }

    private ToolResult result(CommandOutput output, String action, int timeout, List<String> argv) {
        String data = "{\"action\":\"" + Json.escape(action) + "\",\"argv\":[" + argvJson(argv)
                + "],\"exitCode\":" + output.getExitCode() + ",\"timedOut\":" + output.isTimedOut()
                + ",\"truncated\":" + output.isTruncated() + "}";
        if (output.getError().length() > 0) {
            ToolResult failure = ToolResult.failure(output.getError());
            failure.setDataJson(data);
            return failure;
        }
        if (output.isTimedOut()) {
            ToolResult failure = ToolResult.failure(action + " timed out after " + timeout + " seconds");
            failure.setDataJson(data);
            return failure;
        }
        if (output.getExitCode() != 0) {
            ToolResult failure = ToolResult.failure(action + " exited with code " + output.getExitCode());
            failure.setOutput(output.getOutput());
            failure.setDataJson(data);
            return failure;
        }
        ToolResult success = ToolResult.success(output.getOutput());
        success.setDataJson(data);
        return success;
    }

    private String argvJson(List<String> argv) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < argv.size(); index++) {
            if (index > 0) {
                text.append(',');
            }
            text.append('"').append(Json.escape(argv.get(index))).append('"');
        }
        return text.toString();
    }

    private static Map<String, List<List<String>>> defaultAllowList() {
        Map<String, List<List<String>>> list = new HashMap<String, List<List<String>>>();
        List<List<String>> build = new ArrayList<List<String>>();
        add(build, "mvnw.cmd", "compile");
        add(build, "./mvnw", "compile");
        add(build, "mvn", "compile");
        add(build, "gradlew.bat", "build");
        add(build, "./gradlew", "build");
        add(build, "gradle", "build");
        add(build, "npm", "run", "build");
        add(build, "pnpm", "run", "build");
        list.put("build", build);

        List<List<String>> test = new ArrayList<List<String>>();
        add(test, "mvnw.cmd", "test");
        add(test, "./mvnw", "test");
        add(test, "mvn", "test");
        add(test, "gradlew.bat", "test");
        add(test, "./gradlew", "test");
        add(test, "gradle", "test");
        add(test, "npm", "test");
        add(test, "pnpm", "test");
        list.put("test", test);

        List<List<String>> lint = new ArrayList<List<String>>();
        add(lint, "mvnw.cmd", "verify", "-DskipTests");
        add(lint, "./mvnw", "verify", "-DskipTests");
        add(lint, "mvn", "verify", "-DskipTests");
        add(lint, "gradlew.bat", "check");
        add(lint, "./gradlew", "check");
        add(lint, "gradle", "check");
        add(lint, "npm", "run", "lint");
        add(lint, "pnpm", "run", "lint");
        list.put("lint", lint);
        return list;
    }

    private static void add(List<List<String>> target, String... command) {
        target.add(argv(command));
    }

    private static List<String> argv(String... command) {
        List<String> result = new ArrayList<String>();
        for (int index = 0; index < command.length; index++) {
            result.add(command[index]);
        }
        return result;
    }
}
