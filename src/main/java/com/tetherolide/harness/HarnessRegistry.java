package com.tetherolide.harness;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Registry of optional external execution engines; the native engine is separate. */
public final class HarnessRegistry {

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
}
