package com.tetherolide.tool;

import com.tetherolide.policy.PathGuard;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Runs an explicit executable and argument list without a shell. */
public final class TerminalTool extends ToolBase {

    private static final int MAX_ENVIRONMENT_ARGUMENTS = 16;

    public TerminalTool(Path workspace) {
        super(workspace);
    }

    public String name() {
        return "run_command";
    }

    public String description() {
        return "Run an explicit executable with arguments, a timeout and bounded output.";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"command\":{\"type\":\"string\"},"
                + "\"executable\":{\"type\":\"string\"},\"arg0\":{\"type\":\"string\"},"
                + "\"timeout\":{\"type\":\"string\"},\"cwd\":{\"type\":\"string\"},"
                + "\"env0\":{\"type\":\"string\"}},\"required\":[]}";
    }

    public ToolResult execute(String argumentsJson) {
        Plan plan = plan(argumentsJson);
        if (plan.failure != null) {
            return plan.failure;
        }
        CommandOutput output = CommandRunner.start(this.workspace, plan.argv, plan.options).await();
        return result(output, plan.timeout);
    }

    /** Starts the command and returns a handle so another thread can cancel it. */
    public CommandExecution start(String argumentsJson) {
        return start(argumentsJson, null);
    }

    /** Starts the command with an optional live output sink. */
    public CommandExecution start(String argumentsJson, OutputSink sink) {
        Plan plan = plan(argumentsJson);
        if (plan.failure != null) {
            return CommandExecution.failed(plan.failure.getError(), plan.timeout);
        }
        plan.options.setSink(sink);
        return CommandRunner.start(this.workspace, plan.argv, plan.options);
    }

    private Plan plan(String argumentsJson) {
        Plan plan = new Plan();
        Arguments arguments;
        try {
            arguments = Arguments.parse(argumentsJson);
        } catch (IOException error) {
            plan.failure = badArguments(error.getMessage());
            return plan;
        }
        String command = arguments.require("command");
        resolveCommand(plan, arguments, command);
        if (plan.failure != null) {
            return plan;
        }
        appendArgs(plan, arguments);
        if (plan.failure != null) {
            return plan;
        }
        if (plan.argv.isEmpty()) {
            plan.failure = badArguments("no executable was supplied");
            return plan;
        }
        plan.timeout = arguments.integer("timeout", 30, 120);
        plan.options.setTimeoutSeconds(plan.timeout);
        String directory = arguments.get("cwd");
        if (directory != null && directory.length() > 0) {
            plan.options.setWorkingDirectory(directory);
        }
        applyEnvironment(plan, arguments);
        return plan;
    }

    private void resolveCommand(Plan plan, Arguments arguments, String command) {
        if (command != null) {
            if (PathGuard.hasShellRisk(command)) {
                plan.failure = ToolResult.failure(
                        "shell metacharacters are not accepted; use explicit arguments");
                return;
            }
            plan.argv.addAll(CommandLine.tokenize(command));
            return;
        }
        String executable = arguments.require("executable");
        if (executable == null) {
            plan.failure = badArguments("command or executable is required");
            return;
        }
        plan.argv.add(executable);
    }

    private void appendArgs(Plan plan, Arguments arguments) {
        for (int index = 0; index < 256; index++) {
            String extra = arguments.get("arg" + index);
            if (extra == null) {
                return;
            }
            if (PathGuard.hasShellRisk(extra)) {
                plan.failure = ToolResult.failure(
                        "shell metacharacters are not accepted; use plain arguments");
                return;
            }
            plan.argv.add(extra);
        }
    }

    private void applyEnvironment(Plan plan, Arguments arguments) {
        for (int index = 0; index < MAX_ENVIRONMENT_ARGUMENTS; index++) {
            String entry = arguments.get("env" + index);
            if (entry == null) {
                return;
            }
            int equals = entry.indexOf('=');
            if (equals <= 0) {
                plan.failure = badArguments("env" + index + " must be NAME=VALUE");
                return;
            }
            try {
                plan.options.putEnvironment(entry.substring(0, equals),
                        entry.substring(equals + 1));
            } catch (IllegalArgumentException error) {
                plan.failure = badArguments(error.getMessage());
                return;
            }
        }
    }

    private ToolResult result(CommandOutput output, int timeout) {
        String data = "{\"exitCode\":" + output.getExitCode() + ",\"timedOut\":"
                + output.isTimedOut() + ",\"truncated\":" + output.isTruncated() + "}";
        if (output.getError().length() > 0) {
            ToolResult failure = ToolResult.failure(output.getError());
            failure.setDataJson(data);
            return failure;
        }
        if (output.isTimedOut()) {
            ToolResult failure = ToolResult.failure("command timed out after " + timeout + " seconds");
            failure.setDataJson(data);
            return failure;
        }
        ToolResult success = ToolResult.success(output.getOutput());
        success.setDataJson(data);
        return success;
    }

    /** Parsed command request shared by execute and start. */
    private static final class Plan {

        private final List<String> argv;
        private final CommandOptions options;
        private int timeout;
        private ToolResult failure;

        private Plan() {
            this.argv = new ArrayList<String>();
            this.options = new CommandOptions();
            this.timeout = 30;
        }
    }
}
