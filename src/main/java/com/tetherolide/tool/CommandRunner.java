package com.tetherolide.tool;

import com.tetherolide.policy.PathGuard;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Runs an explicit argv with a controlled environment, timeout and bounded output. */
public final class CommandRunner {

    static final long MAX_TIMEOUT_SECONDS = 3600L;

    private static final String[] ALLOWED_NAMES = {"PATH", "SYSTEMROOT", "TEMP"};

    private static final String[] CREDENTIAL_MARKERS = {
        "PASSWORD", "PASSWD", "SECRET", "TOKEN", "APIKEY", "API_KEY",
        "ACCESS_KEY", "PRIVATE", "CREDENTIAL", "AUTH", "COOKIE", "SESSION"
    };

    private CommandRunner() {
    }

    public static CommandOutput run(Path workspace, List<String> argv, long timeoutSeconds) {
        CommandOptions options = new CommandOptions();
        options.setTimeoutSeconds(timeoutSeconds);
        return start(workspace, argv, options).await();
    }

    /**
     * Starts a command and returns a handle for cancellation and live monitoring.
     * Invalid options produce a handle whose await() reports the error.
     */
    public static CommandExecution start(Path workspace, List<String> argv, CommandOptions options) {
        CommandOptions effective = options == null ? new CommandOptions() : options;
        long timeout = boundTimeout(effective.getTimeoutSeconds());
        if (argv == null || argv.isEmpty()) {
            return CommandExecution.failed("no executable was supplied", timeout);
        }
        if (workspace == null) {
            return CommandExecution.failed("workspace is required", timeout);
        }
        String environmentError = validateEnvironment(effective.getEnvironment());
        if (environmentError != null) {
            return CommandExecution.failed(environmentError, timeout);
        }
        Path directory = workingDirectory(workspace, effective.getWorkingDirectory());
        if (directory == null) {
            return CommandExecution.failed(
                    "working directory must be an existing directory inside the workspace", timeout);
        }

        ProcessBuilder builder = new ProcessBuilder(argv);
        builder.directory(directory.toFile());
        copyAllowedEnvironment(builder.environment());
        applyEnvironment(builder.environment(), effective.getEnvironment());

        Process process;
        try {
            process = builder.start();
        } catch (IOException error) {
            return CommandExecution.failed("cannot start process: " + error.getMessage(), timeout);
        }

        OutputSink sink = effective.getSink();
        OutputDrainer standardOutput = new OutputDrainer(
                new MonitoringInputStream(process.getInputStream(), false, sink),
                "tetherolide-stdout");
        OutputDrainer standardError = new OutputDrainer(
                new MonitoringInputStream(process.getErrorStream(), true, sink),
                "tetherolide-stderr");
        standardOutput.start();
        standardError.start();
        return new CommandExecution(process, standardOutput, standardError, timeout);
    }

    static long boundTimeout(long value) {
        if (value < 1L) {
            return 1L;
        }
        if (value > MAX_TIMEOUT_SECONDS) {
            return MAX_TIMEOUT_SECONDS;
        }
        return value;
    }

    /** Kills descendants deepest-first, gracefully then forcibly, before the parent. */
    static void terminate(Process process) {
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
        for (int index = 0; index < ALLOWED_NAMES.length; index++) {
            copy(environment, ALLOWED_NAMES[index]);
        }
    }

    private static void copy(Map<String, String> environment, String name) {
        String value = System.getenv(name);
        if (value != null) {
            environment.put(name, value);
        }
    }

    private static void applyEnvironment(Map<String, String> environment,
            Map<String, String> extra) {
        for (Map.Entry<String, String> entry : extra.entrySet()) {
            environment.put(entry.getKey(), entry.getValue());
        }
    }

    /** Returns an error message, or null when the extra environment is acceptable. */
    private static String validateEnvironment(Map<String, String> extra) {
        if (extra == null) {
            return null;
        }
        if (extra.size() > CommandOptions.MAX_ENVIRONMENT_ENTRIES) {
            return "too many environment entries";
        }
        for (Map.Entry<String, String> entry : extra.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (name == null || name.length() == 0
                    || name.length() > CommandOptions.MAX_ENVIRONMENT_NAME
                    || !validEnvironmentName(name)) {
                return "invalid environment variable name";
            }
            if (value == null || value.length() > CommandOptions.MAX_ENVIRONMENT_VALUE
                    || value.indexOf('\0') >= 0) {
                return "invalid value for environment variable '" + name + "'";
            }
            if (isProtectedName(name)) {
                return "environment variable '" + name + "' cannot override the default allow-list";
            }
            if (looksLikeCredential(name)) {
                return "environment variable '" + name + "' looks like a credential and is not allowed";
            }
        }
        return null; // why: null means the environment is allowed
    }

    private static boolean validEnvironmentName(String name) {
        char first = name.charAt(0);
        if (!Character.isLetter(first) && first != '_') {
            return false;
        }
        for (int index = 1; index < name.length(); index++) {
            char current = name.charAt(index);
            if (!Character.isLetterOrDigit(current) && current != '_') {
                return false;
            }
        }
        return true;
    }

    private static boolean isProtectedName(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        for (int index = 0; index < ALLOWED_NAMES.length; index++) {
            if (ALLOWED_NAMES[index].equals(upper)) {
                return true;
            }
        }
        return false;
    }

    private static boolean looksLikeCredential(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        for (int index = 0; index < CREDENTIAL_MARKERS.length; index++) {
            if (upper.indexOf(CREDENTIAL_MARKERS[index]) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static Path workingDirectory(Path workspace, String requested) {
        Path root = workspace.toAbsolutePath().normalize();
        if (requested == null || requested.trim().length() == 0) {
            return Files.isDirectory(root) ? root : null;
        }
        if (requested.length() > CommandOptions.MAX_PATH_LENGTH) {
            return null; // why: an over-long path is rejected
        }
        Path resolved = PathGuard.resolveWithin(root, requested);
        if (resolved == null || !Files.isDirectory(resolved)) {
            return null; // why: an unresolved or non-directory path is rejected
        }
        return resolved;
    }
}
