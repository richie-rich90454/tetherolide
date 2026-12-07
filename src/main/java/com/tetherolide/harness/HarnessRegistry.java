package com.tetherolide.harness;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Registry of optional external execution engines; the native engine is separate. */
public final class HarnessRegistry {

    private static final long CLOSE_TIMEOUT_MILLIS = 5000L;

    private final Map<String, HarnessAdapter> adapters = new HashMap<String, HarnessAdapter>();

    public HarnessRegistry(String codexExecutable, String openCodeUrl,
                           String claudeExecutable, String acpExecutable) {
        if (codexExecutable != null && codexExecutable.length() > 0) {
            register(new CodexHarnessAdapter(codexExecutable));
        }
        if (openCodeUrl != null && openCodeUrl.length() > 0) {
            register(new OpenCodeHarnessAdapter(openCodeUrl));
        }
        if (claudeExecutable != null && claudeExecutable.length() > 0) {
            register(new ClaudeCodeHarnessAdapter(claudeExecutable));
        }
        if (acpExecutable != null && acpExecutable.length() > 0) {
            register(new AcpHarnessAdapter(acpExecutable, ""));
        }
    }

    public void register(HarnessAdapter adapter) {
        adapters.put(adapter.descriptor().getId(), adapter);
    }

    public HarnessAdapter find(String id) {
        return adapters.get(id);
    }

    public List<HarnessDescriptor> descriptors() {
        ArrayList<HarnessDescriptor> result = new ArrayList<HarnessDescriptor>();
        java.util.Iterator<Map.Entry<String, HarnessAdapter>> iterator =
            adapters.entrySet().iterator();
        while (iterator.hasNext()) {
            result.add(iterator.next().getValue().descriptor());
        }
        return result;
    }

    public List<HarnessAdapter> all() {
        ArrayList<HarnessAdapter> result = new ArrayList<HarnessAdapter>();
        java.util.Iterator<Map.Entry<String, HarnessAdapter>> iterator =
            adapters.entrySet().iterator();
        while (iterator.hasNext()) {
            result.add(iterator.next().getValue());
        }
        return result;
    }

    /** Terminates process-backed adapters within a bounded wait, for application exit. */
    public void close() {
        ArrayList<HarnessAdapter> targets = new ArrayList<HarnessAdapter>();
        java.util.Iterator<Map.Entry<String, HarnessAdapter>> iterator =
            adapters.entrySet().iterator();
        while (iterator.hasNext()) {
            HarnessAdapter adapter = iterator.next().getValue();
            // Codex and ACP own JsonRpcTransport child processes.
            if (adapter instanceof CodexHarnessAdapter || adapter instanceof AcpHarnessAdapter) {
                targets.add(adapter);
            }
        }
        if (targets.isEmpty()) {
            return;
        }
        Thread worker = new Thread(new CloseTask(targets), "tetherolide-harness-close");
        worker.setDaemon(true);
        worker.start();
        try {
            worker.join(CLOSE_TIMEOUT_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        if (worker.isAlive()) {
            worker.interrupt();
        }
    }

    private static final class CloseTask implements Runnable {

        private final ArrayList<HarnessAdapter> targets;

        CloseTask(ArrayList<HarnessAdapter> values) {
            this.targets = values;
        }

        public void run() {
            for (int index = 0; index < targets.size(); index++) {
                try {
                    targets.get(index).terminate("");
                } catch (Exception ignored) {
                    // Exit must continue even if one adapter cannot be stopped.
                }
            }
        }
    }
}
