package com.tetherolide.tool;

import com.tetherolide.policy.PathGuard;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Runs an explicit executable and argument list without a shell. */
public final class TerminalTool extends ToolBase {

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
                + "\"timeout\":{\"type\":\"string\"}},\"required\":[]}";
    }

    public ToolResult execute(String argumentsJson) {
        Arguments arguments;
        try {
            arguments = Arguments.parse(argumentsJson);
        } catch (IOException error) {
            return badArguments(error.getMessage());
        }
        List<String> argv = new ArrayList<String>();
        String command = arguments.require("command");
        if (command != null) {
            if (PathGuard.hasShellRisk(command)) {
                return ToolResult.failure("shell metacharacters are not accepted; use explicit arguments");
            }
            argv.addAll(CommandLine.tokenize(command));
        } else {
            String executable = arguments.require("executable");
            if (executable == null) {
                return badArguments("command or executable is required");
            }
            argv.add(executable);
        }
        for (int index = 0; index < 256; index++) {
            String extra = arguments.get("arg" + index);
            if (extra == null) {
                break;
            }
            if (PathGuard.hasShellRisk(extra)) {
                return ToolResult.failure("shell metacharacters are not accepted; use plain arguments");
            }
            argv.add(extra);
        }
        if (argv.isEmpty()) {
            return badArguments("no executable was supplied");
        }
        int timeout = arguments.integer("timeout", 30, 120);
        CommandOutput output = CommandRunner.run(this.workspace, argv, timeout);
        return result(output, timeout);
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
}
