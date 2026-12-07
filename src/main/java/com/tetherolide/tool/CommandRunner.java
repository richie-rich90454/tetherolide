package com.tetherolide.tool;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Runs an explicit argv with a controlled environment, timeout and bounded output. */
public final class CommandRunner {

    private CommandRunner() {
    }

    public static CommandOutput run(Path workspace, List<String> argv, long timeoutSeconds) {
        CommandOutput result = new CommandOutput();
        if (argv == null || argv.isEmpty()) {
            result.setError("no executable was supplied");
            return result;
        }
        ProcessBuilder builder = new ProcessBuilder(argv);
        builder.directory(workspace.toFile());
        copyAllowedEnvironment(builder.environment());

        Process process;
        try {
            process = builder.start();
        } catch (IOException error) {
            result.setError("cannot start process: " + error.getMessage());
            return result;
        }

        OutputDrainer standardOutput = new OutputDrainer(process.getInputStream(), "tetherolide-stdout");
        OutputDrainer standardError = new OutputDrainer(process.getErrorStream(), "tetherolide-stderr");
        standardOutput.start();
        standardError.start();

        boolean finished = false;
        try {
            finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            result.setError("process wait was interrupted");
        }
        if (!finished) {
            result.setTimedOut(true);
            terminate(process);
        } else {
            result.setExitCode(process.exitValue());
        }
        join(standardOutput);
        join(standardError);

        String output = standardOutput.text();
        String errors = standardError.text();
        if (errors.length() > 0) {
            output = output.length() == 0 ? errors : output + "\n" + errors;
        }
        if (standardOutput.isTruncated() || standardError.isTruncated()) {
            result.setTruncated(true);
            output = output + "\n[output truncated]";
        }
        result.setOutput(output);
        return result;
    }

    /** Kills descendants deepest-first, gracefully then forcibly, before the parent. */
    private static void terminate(Process process) {
        ArrayList<ProcessHandle> descendants = new ArrayList<ProcessHandle>();
        Iterator<ProcessHandle> handles = process.toHandle().descendants().iterator();
        while (handles.hasNext()) {
            descendants.add(handles.next());
        }
        Collections.reverse(descendants);
        for (int index = 0; index < descendants.size(); index++) {
            descendants.get(index).destroy();
        }
        process.destroy();
        try {
            if (!process.waitFor(1L, TimeUnit.SECONDS)) {
                for (int index = 0; index < descendants.size(); index++) {
                    if (descendants.get(index).isAlive()) {
                        descendants.get(index).destroyForcibly();
                    }
                }
                process.destroyForcibly();
                process.waitFor(1L, TimeUnit.SECONDS);
            }
            for (int index = 0; index < descendants.size(); index++) {
                if (descendants.get(index).isAlive()) {
                    descendants.get(index).destroyForcibly();
                }
            }
        } catch (InterruptedException error) {
            for (int index = 0; index < descendants.size(); index++) {
                if (descendants.get(index).isAlive()) {
                    descendants.get(index).destroyForcibly();
                }
            }
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    private static void copyAllowedEnvironment(Map<String, String> environment) {
        environment.clear();
        copy(environment, "PATH");
        copy(environment, "SYSTEMROOT");
        copy(environment, "TEMP");
    }

    private static void copy(Map<String, String> environment, String name) {
        String value = System.getenv(name);
        if (value != null) {
            environment.put(name, value);
        }
    }

    private static void join(OutputDrainer drainer) {
        try {
            drainer.join(5000L);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }
}
