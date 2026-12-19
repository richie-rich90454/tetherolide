package com.tetherolide.plugin;

import com.tetherolide.tool.SimpleToolRegistry;
import com.tetherolide.tool.ToolRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Dependency resolution, ordering, bounds and failure reasons for plugins. */
public class PluginDependencyTest {

    @Test
    public void dependencyOrderingStartsDependenciesFirst() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-dependency-order-");
        PluginRegistry registry = null;
        try {
            Path launcher = PluginTestSupport.writeLauncher(directory);
            writePlugin(directory, launcher, "base", "1.0.0", "[]", true);
            writePlugin(directory, launcher, "mid", "1.0.0", "[\"base@1.0.0\"]", true);
            writePlugin(directory, launcher, "app", "1.0.0", "[\"mid\"]", true);

            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            Assertions.assertEquals(Arrays.asList("base", "mid", "app"),
                registry.startOrder("app"));

            registry.start("app");
            Assertions.assertTrue(registry.isRunning("base"));
            Assertions.assertTrue(registry.isRunning("mid"));
            Assertions.assertTrue(registry.isRunning("app"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void stoppingDependencyStopsDependentsFirst() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-dependency-stop-");
        PluginRegistry registry = null;
        try {
            Path launcher = PluginTestSupport.writeLauncher(directory);
            writePlugin(directory, launcher, "base", "1.0.0", "[]", true);
            writePlugin(directory, launcher, "app", "1.0.0", "[\"base\"]", true);

            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            registry.start("app");
            Assertions.assertTrue(registry.isRunning("base"));
            Assertions.assertTrue(registry.isRunning("app"));
            Assertions.assertEquals(Arrays.asList("app", "base"),
                registry.stopOrder("base"));

            registry.stop("base");
            Assertions.assertFalse(registry.isRunning("app"));
            Assertions.assertFalse(registry.isRunning("base"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void missingDependencyFailsWithReasonAndNeverStarts() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-dependency-missing-");
        PluginRegistry registry = null;
        try {
            Path launcher = PluginTestSupport.writeLauncher(directory);
            writePlugin(directory, launcher, "app", "1.0.0", "[\"ghost\"]", true);

            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            PluginDescriptor descriptor = registry.getDescriptor("app");
            Assertions.assertEquals(PluginDescriptor.Status.DEPENDENCY_FAILED,
                descriptor.getStatus());
            Assertions.assertTrue(descriptor.getReason().contains("Missing plugin dependency"),
                descriptor.getReason());
            Assertions.assertTrue(descriptor.getReason().contains("ghost"),
                descriptor.getReason());
            try {
                registry.start("app");
                Assertions.fail("a plugin with a missing dependency must not start");
            } catch (IOException error) {
                Assertions.assertTrue(error.getMessage().contains("ghost"), error.getMessage());
            }
            Assertions.assertNull(registry.getProcess("app"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void cyclicDependencyFailsWithCycleReason() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-dependency-cycle-");
        PluginRegistry registry = null;
        try {
            Path launcher = PluginTestSupport.writeLauncher(directory);
            writePlugin(directory, launcher, "a", "1.0.0", "[\"b\"]", true);
            writePlugin(directory, launcher, "b", "1.0.0", "[\"a\"]", true);

            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            PluginDescriptor first = registry.getDescriptor("a");
            PluginDescriptor second = registry.getDescriptor("b");
            Assertions.assertEquals(PluginDescriptor.Status.DEPENDENCY_FAILED,
                first.getStatus());
            Assertions.assertEquals(PluginDescriptor.Status.DEPENDENCY_FAILED,
                second.getStatus());
            Assertions.assertTrue(first.getReason().contains("cycle"), first.getReason());
            Assertions.assertTrue(second.getReason().contains("cycle"), second.getReason());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void versionMismatchFailsWithMinimumVersionReason() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-dependency-version-");
        PluginRegistry registry = null;
        try {
            Path launcher = PluginTestSupport.writeLauncher(directory);
            writePlugin(directory, launcher, "dep", "1.2.0", "[]", true);
            writePlugin(directory, launcher, "app", "1.0.0", "[\"dep@2.0.0\"]", true);

            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            PluginDescriptor app = registry.getDescriptor("app");
            Assertions.assertEquals(PluginDescriptor.Status.DEPENDENCY_FAILED,
                app.getStatus());
            Assertions.assertTrue(app.getReason().contains("does not satisfy minimum"),
                app.getReason());
            Assertions.assertEquals(PluginDescriptor.Status.REGISTERED,
                registry.getDescriptor("dep").getStatus());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void untrustedDependencyFailsWithReasonAndNoToolsRegister() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-dependency-untrusted-");
        PluginRegistry registry = null;
        try {
            Path launcher = PluginTestSupport.writeLauncher(directory);
            writePlugin(directory, launcher, "dep", "1.0.0", "[]", false);
            writePlugin(directory, launcher, "app", "1.0.0", "[\"dep\"]", true);

            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            Assertions.assertEquals(PluginDescriptor.Status.UNTRUSTED,
                registry.getDescriptor("dep").getStatus());
            PluginDescriptor app = registry.getDescriptor("app");
            Assertions.assertEquals(PluginDescriptor.Status.DEPENDENCY_FAILED,
                app.getStatus());
            Assertions.assertTrue(app.getReason().contains("untrusted"), app.getReason());

            ToolRegistry tools = new SimpleToolRegistry();
            registry.registerTools(tools);
            Assertions.assertEquals(0, tools.all().size());
            Assertions.assertNull(registry.getProcess("dep"));
            Assertions.assertNull(registry.getProcess("app"));
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void dependencyChainBeyondMaximumDepthIsRejected() throws Exception {
        Path directory = Files.createTempDirectory("tetherolide-dependency-depth-");
        PluginRegistry registry = null;
        try {
            Path launcher = PluginTestSupport.writeLauncher(directory);
            writePlugin(directory, launcher, "p0", "1.0.0", "[]", true);
            for (int index = 1; index < 18; index++) {
                writePlugin(directory, launcher, "p" + index, "1.0.0",
                    "[\"p" + (index - 1) + "\"]", true);
            }

            registry = PluginTestSupport.registry(directory);
            registry.loadDirectory();
            PluginDescriptor root = registry.getDescriptor("p17");
            Assertions.assertEquals(PluginDescriptor.Status.DEPENDENCY_FAILED,
                root.getStatus());
            Assertions.assertTrue(root.getReason().contains("maximum depth"),
                root.getReason());
        } finally {
            if (registry != null) {
                registry.stopAll();
            }
            PluginTestSupport.deleteTree(directory);
        }
    }

    @Test
    public void versionComparisonIsNumericPerSegment() {
        Assertions.assertTrue(PluginDependency.compareVersions("1.10.0", "1.9.9") > 0);
        Assertions.assertEquals(0, PluginDependency.compareVersions("2.0", "2.0.0"));
        Assertions.assertTrue(PluginDependency.compareVersions("1.0.0", "1.0.1") < 0);
        Assertions.assertTrue(PluginDependency.compareVersions("v3.1", "3.0.9") > 0);
    }

    private static void writePlugin(Path directory, Path launcher, String id, String version,
            String dependenciesJson, boolean trusted) throws IOException {
        String manifest = manifestJson(id, version, dependenciesJson, launcher, trusted);
        if (trusted) {
            manifest = PluginTestSupport.signed(manifest);
        }
        PluginTestSupport.write(directory, id + ".json", manifest);
    }

    private static String manifestJson(String id, String version, String dependenciesJson,
            Path entrypoint, boolean trusted) throws IOException {
        String hash = PluginIntegrity.sha256(entrypoint);
        StringBuilder argumentText = new StringBuilder();
        ArrayList<String> arguments = PluginTestSupport.arguments();
        for (int index = 0; index < arguments.size(); index++) {
            if (index > 0) {
                argumentText.append(',');
            }
            argumentText.append(PluginJson.quote(arguments.get(index)));
        }
        return "{\"id\":" + PluginJson.quote(id) + ",\"name\":\"Dependency Fixture\","
            + "\"version\":" + PluginJson.quote(version) + ",\"protocolVersion\":\"1\","
            + "\"capabilities\":[\"tool:echo\"],\"permissions\":[\"tool:echo\"],"
            + "\"executable\":" + PluginJson.quote(entrypoint.toAbsolutePath().toString())
            + ",\"entrypoint\":" + PluginJson.quote(entrypoint.getFileName().toString())
            + ",\"arguments\":[" + argumentText.toString() + "],"
            + "\"dependencies\":" + dependenciesJson + ",\"publisher\":\"Tetherolide Tests\","
            + "\"license\":\"GPL-3.0-only\",\"integrity\":" + PluginJson.quote(hash)
            + ",\"trusted\":" + trusted + "}";
    }
}
