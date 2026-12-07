package com.tetherolide.tool;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Removal semantics and concurrent register/unregister safety. */
public final class ToolRegistryUnregisterTest {

    @Test
    public void unregisterRemovesOnlyTheNamedTool() {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        registry.register(new NamedTool("alpha"));
        registry.register(new NamedTool("beta"));

        Assertions.assertTrue(registry.unregister("alpha"));
        Assertions.assertNull(registry.find("alpha"));
        Assertions.assertNotNull(registry.find("beta"));
        Assertions.assertFalse(registry.unregister("alpha"));
        Assertions.assertFalse(registry.unregister(null));
    }

    @Test
    public void unregisterAllRemovesMatchingPrefixAndRefusesEmptyPrefix() {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        registry.register(new NamedTool("plugin_one_echo"));
        registry.register(new NamedTool("plugin_one_read"));
        registry.register(new NamedTool("plugin_two_echo"));
        registry.register(new NamedTool("native"));

        Assertions.assertEquals(0, registry.unregisterAll(""));
        Assertions.assertEquals(0, registry.unregisterAll(null));
        Assertions.assertEquals(4, registry.all().size());

        Assertions.assertEquals(2, registry.unregisterAll("plugin_one_"));
        Assertions.assertNull(registry.find("plugin_one_echo"));
        Assertions.assertNull(registry.find("plugin_one_read"));
        Assertions.assertNotNull(registry.find("plugin_two_echo"));
        Assertions.assertNotNull(registry.find("native"));
    }

    @Test
    public void readOnlyRegistryKeepsDefaultNoOpBehavior() {
        ToolRegistry registry = new ReadOnlyRegistry(new NamedTool("only"));
        Assertions.assertNotNull(registry.find("only"));
        Assertions.assertFalse(registry.unregister("only"));
        Assertions.assertEquals(0, registry.unregisterAll("on"));
        Assertions.assertNotNull(registry.find("only"));
    }

    @Test
    public void concurrentRegisterAndUnregisterIsSafe() throws Exception {
        SimpleToolRegistry registry = new SimpleToolRegistry();
        registry.register(new NamedTool("shared"));
        ArrayList<Throwable> failures = new ArrayList<Throwable>();
        ArrayList<Thread> threads = new ArrayList<Thread>();
        for (int worker = 0; worker < 4; worker++) {
            threads.add(new Thread(new RegistryWorker(registry, worker, failures)));
        }
        for (int index = 0; index < threads.size(); index++) {
            threads.get(index).start();
        }
        for (int index = 0; index < threads.size(); index++) {
            threads.get(index).join(30000L);
        }
        Assertions.assertTrue(failures.isEmpty(),
            failures.isEmpty() ? "" : failures.get(0).toString());
        Assertions.assertNotNull(registry.find("shared"));
        Assertions.assertEquals(1, registry.all().size());
    }

    /** Named tool with no behavior beyond its name. */
    private static final class NamedTool implements Tool {

        private final String name;

        NamedTool(String value) {
            this.name = value;
        }

        public String name() {
            return name;
        }

        public String description() {
            return name;
        }

        public String inputSchemaJson() {
            return "{\"type\":\"object\"}";
        }

        public ToolResult execute(String argumentsJson) {
            return ToolResult.success(name);
        }
    }

    /** Minimal registry that only supports lookup, so it inherits the defaults. */
    private static final class ReadOnlyRegistry implements ToolRegistry {

        private final ArrayList<Tool> tools = new ArrayList<Tool>();

        ReadOnlyRegistry(Tool tool) {
            tools.add(tool);
        }

        public void register(Tool tool) {
            tools.add(tool);
        }

        public Tool find(String name) {
            for (int index = 0; index < tools.size(); index++) {
                if (tools.get(index).name().equals(name)) {
                    return tools.get(index);
                }
            }
            return null;
        }

        public List<Tool> all() {
            return new ArrayList<Tool>(tools);
        }
    }

    /** Registers and unregisters its own names repeatedly to expose races. */
    private static final class RegistryWorker implements Runnable {

        private final SimpleToolRegistry registry;
        private final int worker;
        private final List<Throwable> failures;

        RegistryWorker(SimpleToolRegistry registryValue, int workerValue,
                List<Throwable> failuresValue) {
            this.registry = registryValue;
            this.worker = workerValue;
            this.failures = failuresValue;
        }

        public void run() {
            try {
                for (int round = 0; round < 500; round++) {
                    String name = "worker_" + worker + "_" + round;
                    registry.register(new NamedTool(name));
                    registry.find(name);
                    registry.all();
                    registry.unregister(name);
                }
            } catch (Throwable error) {
                synchronized (failures) {
                    failures.add(error);
                }
            }
        }
    }
}
