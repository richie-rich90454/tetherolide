package com.tetherolide.tool;

import java.util.List;

/** Lookup of tools by name. */
public interface ToolRegistry {

    void register(Tool tool);

    Tool find(String name);

    List<Tool> all();

    /**
     * Removes one tool by name and reports whether it was present.
     * The default does nothing: a read-only registry cannot remove entries,
     * so only mutable registries override it.
     */
    default boolean unregister(String name) {
        return false;
    }

    /**
     * Removes every tool whose name starts with ownerPrefix and returns the count.
     * Owner prefixes tie tools to the plugin or server that registered them.
     * An empty prefix is refused so a caller cannot erase the whole registry.
     */
    default int unregisterAll(String ownerPrefix) {
        if (ownerPrefix == null || ownerPrefix.length() == 0) {
            return 0;
        }
        int removed = 0;
        List<Tool> current = all();
        for (int index = 0; index < current.size(); index++) {
            Tool tool = current.get(index);
            if (tool == null || tool.name() == null) {
                continue;
            }
            if (tool.name().startsWith(ownerPrefix) && unregister(tool.name())) {
                removed++;
            }
        }
        return removed;
    }
}
