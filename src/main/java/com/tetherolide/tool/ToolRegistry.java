package com.tetherolide.tool;

import java.util.List;

/** Lookup of tools by name. */
public interface ToolRegistry {

    void register(Tool tool);

    Tool find(String name);

    List<Tool> all();
}
