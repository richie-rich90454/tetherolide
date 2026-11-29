package com.tetherolide.policy;

import java.util.UUID;

/** One declarative rule. More specific rules win; deny always beats allow. */
public class PermissionRule {

    private UUID id;
    private PermissionOutcome effect;
    private String workspace;
    private String tool;
    private String operation;
    private String pathPattern;
    private String commandPattern;
    private int priority;
    private boolean enabled;

    public PermissionRule() {
        this.id = com.tetherolide.domain.Ids.newId();
        this.effect = PermissionOutcome.ASK;
        this.workspace = "*";
        this.tool = "*";
        this.operation = "*";
        this.pathPattern = "*";
        this.commandPattern = "*";
        this.enabled = true;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID value) {
        this.id = value;
    }

    public PermissionOutcome getEffect() {
        return effect;
    }

    public void setEffect(PermissionOutcome value) {
        this.effect = value;
    }

    public String getWorkspace() {
        return workspace;
    }

    public void setWorkspace(String value) {
        this.workspace = value;
    }

    public String getTool() {
        return tool;
    }

    public void setTool(String value) {
        this.tool = value;
    }

    public String getOperation() {
        return operation;
    }

    public void setOperation(String value) {
        this.operation = value;
    }

    public String getPathPattern() {
        return pathPattern;
    }

    public void setPathPattern(String value) {
        this.pathPattern = value;
    }

    public String getCommandPattern() {
        return commandPattern;
    }
    public void setCommandPattern(String value) {
        this.commandPattern = value;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int value) {
        this.priority = value;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean value) {
        this.enabled = value;
    }
}
