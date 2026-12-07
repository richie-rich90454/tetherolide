package com.tetherolide.harness;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Registry of optional external execution engines; the native engine is separate. */
public final class HarnessRegistry {

    private static final long CLOSE_TIMEOUT_MILLIS = 5000L;

    private final Map<String, HarnessAdapter> adapters = new HashMap<String, HarnessAdapter>();
    private HarnessPermissionGate permissionGate;
    private HarnessResourceMonitor resourceMonitor;

    public HarnessRegistry(String codexExecutable, String openCodeUrl,
                           String claudeExecutable, String acpExecutable) {
        this(codexExecutable, openCodeUrl, claudeExecutable, acpExecutable, null, null);
    }

    public HarnessRegistry(String codexExecutable, String openCodeUrl,
                           String claudeExecutable, String acpExecutable,
                           HarnessPermissionGate permissionGateValue,
                           HarnessResourceMonitor resourceMonitorValue) {
        this.permissionGate = permissionGateValue;
        this.resourceMonitor = resourceMonitorValue;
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
        applyPolicy(adapter);
    }

    /** Applies a permission gate and resource monitor to every registered adapter. */
    public void configurePolicy(HarnessPermissionGate gate, HarnessResourceMonitor monitor) {
        this.permissionGate = gate;
        this.resourceMonitor = monitor;
        java.util.Iterator<Map.Entry<String, HarnessAdapter>> iterator =
            adapters.entrySet().iterator();
        while (iterator.hasNext()) {
            applyPolicy(iterator.next().getValue());
        }
    }

    private void applyPolicy(HarnessAdapter adapter) {
        if (!(adapter instanceof HarnessPolicyAware)) {
            return;
        }
        HarnessPolicyAware aware = (HarnessPolicyAware) adapter;
        if (this.permissionGate != null) {
            aware.setPermissionGate(this.permissionGate);
        }
        if (this.resourceMonitor != null) {
            aware.setResourceMonitor(this.resourceMonitor);
        }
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
