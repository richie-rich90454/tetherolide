package com.tetherolide.provider;

/** A provider-independent function call or its matching tool result. */
public final class ToolCall {

    private final String id;
    private final String name;
    private final String arguments;

    public ToolCall(String idValue, String nameValue, String argumentsValue) {
        this.id = idValue == null ? "" : idValue;
        this.name = nameValue == null ? "" : nameValue;
        this.arguments = argumentsValue == null || argumentsValue.length() == 0
            ? "{}" : argumentsValue;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getArguments() {
        return arguments;
    }
}
