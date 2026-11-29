package com.tetherolide.agent;

/** One parsed tool call emitted by a model. */
public class ToolInvocation {

    private final String name;
    private final String arguments;

    public ToolInvocation(String nameValue, String argumentsValue) {
        this.name = nameValue;
        this.arguments = argumentsValue;
    }

    public String getName() {
        return name;
    }

    public String getArguments() {
        return arguments;
    }
}
