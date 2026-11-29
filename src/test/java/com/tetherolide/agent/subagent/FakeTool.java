package com.tetherolide.agent.subagent;

import com.tetherolide.tool.Tool;
import com.tetherolide.tool.ToolResult;

/** Minimal real tool used to verify delegated tool execution. */
class FakeTool implements Tool {

    private final String name;

    FakeTool(String nameValue) {
        this.name = nameValue;
    }

    public String name() {
        return name;
    }

    public String description() {
        return "returns a fixed acknowledgement";
    }

    public String inputSchemaJson() {
        return "{\"type\":\"object\"}";
    }

    public ToolResult execute(String argumentsJson) {
        return ToolResult.success(name + "-ok");
    }
}
