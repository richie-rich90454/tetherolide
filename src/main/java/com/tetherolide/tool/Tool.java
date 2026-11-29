package com.tetherolide.tool;

/** A real tool that can be exposed to the native agent. */
public interface Tool {

    String name();

    String description();

    String inputSchemaJson();

    ToolResult execute(String argumentsJson);
}
