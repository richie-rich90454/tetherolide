package com.tetherolide.plugin;

import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;

/**
 * A plugin process that dies mid-request: the call fails, later calls fail, and once
 * the dead process is shut down its tools are unregistered and can never run again.
 */
@Timeout(60)
public class PluginCrashTest {

    private static final long SHORT_TIMEOUT_MS = 1500L;

    @Test
    public void crashingProcessFailsTheInFlightRequestAndEveryLaterRequest() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-plugin-crash-");
        PluginProcess process = new PluginProcess(PluginTestSupport.executable(),
            crashingArguments(), directory);
        try {
            process.start();
            String handshake = process.request("initialize", "{}", 3000L);
            Assertions.assertTrue(handshake.contains("\"protocolVersion\":\"1\""), handshake);

            IOException inFlight = Assertions.assertThrows(IOException.class,
                new CrashRequest(process));
            Assertions.assertNotNull(inFlight.getMessage());
            Assertions.assertTrue(inFlight.getMessage().length() > 0);

            IOException later = Assertions.assertThrows(IOException.class,
                new InitializeRequest(process));
            Assertions.assertNotNull(later.getMessage());

            process.close();
            Assertions.assertFalse(process.isRunning());
            IOException closed = Assertions.assertThrows(IOException.class,
                new InitializeRequest(process));
            Assertions.assertTrue(closed.getMessage().contains("not running"), closed.getMessage());
        } finally {
            process.close();
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void crashedPluginToolsAreDroppedAndCanNeverExecuteAgain() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-plugin-crash-registry-");
        PluginRegistry registry = null;
        try {
            Path launcher = writeCrashLauncher(directory);
            PluginTestSupport.write(directory, "crashy.json",
                PluginTestSupport.signed(crashManifest(launcher)));
            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            SimpleToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            Tool echo = tools.find("plugin_crashy_echo");
            Assertions.assertNotNull(echo);
            Assertions.assertTrue(echo.execute("{}").isOk());

            PluginProcess process = registry.getProcess("crashy");
            Assertions.assertNotNull(process);
            Assertions.assertThrows(IOException.class, new CrashRequest(process));

            process.close();
            Assertions.assertFalse(registry.isRunning("crashy"));
            Assertions.assertTrue(registry.unregisterDeadTools() > 0);
            Assertions.assertNull(tools.find("plugin_crashy_echo"));

            // A caller that kept the old reference must be refused, not served by a dead process.
            ToolResult late = echo.execute("{}");
            Assertions.assertFalse(late.isOk());
            Assertions.assertTrue(late.getError().contains("not connected"), late.getError());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    private static ArrayList<String> crashingArguments() {
        ArrayList<String> values = new ArrayList<String>();
        values.add("-cp");
        values.add(System.getProperty("java.class.path"));
        values.add("com.tetherolide.plugin.CrashingPluginProcess");
        return values;
    }

    private static Path writeCrashLauncher(Path directory) throws IOException {
        String java = PluginTestSupport.executable();
        String classpath = System.getProperty("java.class.path");
        Path file;
        String script;
        if (File.separatorChar == '\\') {
            file = directory.resolve("crash-launcher.cmd");
            script = "@echo off\r\n\"" + java + "\" -cp \"" + classpath + "\" "
                + "com.tetherolide.plugin.CrashingPluginProcess\r\n";
        } else {
            file = directory.resolve("crash-launcher.sh");
            script = "#!/bin/sh\nexec \"" + java + "\" -cp \"" + classpath + "\" "
                + "com.tetherolide.plugin.CrashingPluginProcess \"$@\"\n";
        }
        Files.write(file, script.getBytes(StandardCharsets.UTF_8));
        file.toFile().setExecutable(true);
        return file;
    }

    private static String crashManifest(Path launcher) throws IOException {
        String hash = PluginIntegrity.sha256(launcher);
        return "{\"id\":\"crashy\",\"name\":\"Crash Fixture\",\"version\":\"1.0.0\","
            + "\"protocolVersion\":\"1\",\"capabilities\":[\"tool:echo\"],"
            + "\"permissions\":[\"tool:echo\"],\"executable\":"
            + PluginJson.quote(launcher.toAbsolutePath().toString())
            + ",\"entrypoint\":" + PluginJson.quote(launcher.getFileName().toString())
            + ",\"arguments\":[],\"dependencies\":[],\"publisher\":\"Tetherolide Tests\","
            + "\"license\":\"GPL-3.0-only\",\"integrity\":" + PluginJson.quote(hash)
            + ",\"trusted\":true}";
    }

    private static final class CrashRequest implements Executable {

        private final PluginProcess process;

        CrashRequest(PluginProcess value) {
            this.process = value;
        }

        public void execute() throws IOException {
            this.process.request("crash", "{}", SHORT_TIMEOUT_MS);
        }
    }

    private static final class InitializeRequest implements Executable {

        private final PluginProcess process;

        InitializeRequest(PluginProcess value) {
            this.process = value;
        }

        public void execute() throws IOException {
            this.process.request("initialize", "{}", SHORT_TIMEOUT_MS);
        }
    }
}
