package com.tetherolide.tool;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** Locates the running Java binary and builds probe argv for terminal tests. */
final class ProbeCommand {

    private ProbeCommand() {
    }

    static String javaExecutable() {
        Path candidate = Paths.get(System.getProperty("java.home"), "bin", "java");
        if (Files.isRegularFile(candidate)) {
            return candidate.toString();
        }
        // why: Windows stores the launcher as java.exe while ProcessBuilder accepts "java"
        Path windows = Paths.get(candidate.toString() + ".exe");
        if (Files.isRegularFile(windows)) {
            return windows.toString();
        }
        return null;
    }

    static String classpath() {
        try {
            return Paths.get(ProcessProbe.class.getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).toString();
        } catch (Exception error) {
            return null;
        }
    }

    static List<String> argv(String... probeArguments) {
        List<String> arguments = new ArrayList<String>();
        arguments.add(javaExecutable());
        arguments.add("-cp");
        arguments.add(classpath());
        arguments.add("com.tetherolide.tool.ProcessProbe");
        for (int index = 0; index < probeArguments.length; index++) {
            arguments.add(probeArguments[index]);
        }
        return arguments;
    }
}
