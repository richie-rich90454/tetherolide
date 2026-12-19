package com.tetherolide.tool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Hash-based tool lookup with deterministic listing. */
public final class SimpleToolRegistry implements ToolRegistry {

    private final Map<String, Tool> tools;

    public SimpleToolRegistry() {
        this.tools = new HashMap<String, Tool>();
    }

    public synchronized void register(Tool tool) {
        if (tool != null && tool.name() != null) {
            this.tools.put(tool.name(), tool);
        }
    }

    public synchronized Tool find(String name) {
        if (name == null) {
            return null; // why: an absent name matches no tool
        }
        return this.tools.get(name);
    }

    public synchronized List<Tool> all() {
        List<Tool> result = new ArrayList<Tool>(this.tools.values());
        Collections.sort(result, new ToolNameComparator());
        return result;
    }

    public synchronized boolean unregister(String name) {
        if (name == null) {
            return false;
        }
        return this.tools.remove(name) != null;
    }

    public synchronized int unregisterAll(String ownerPrefix) {
        if (ownerPrefix == null || ownerPrefix.length() == 0) {
            return 0;
        }
        ArrayList<String> matching = new ArrayList<String>();
        for (String name : this.tools.keySet()) {
            if (name.startsWith(ownerPrefix)) {
                matching.add(name);
            }
        }
        for (int index = 0; index < matching.size(); index++) {
            this.tools.remove(matching.get(index));
        }
        return matching.size();
    }
}
