package com.tetherolide.context;

/**
 * One named piece of the stable prefix. Components are ordered by kind, never by
 * insertion order, so two callers that supply the same parts get the same bytes.
 */
public final class ContextComponent {

    public static final String SYSTEM = "system";
    public static final String APPLICATION = "application";
    public static final String WORKSPACE = "workspace";
    public static final String TOOLS = "tools";
    public static final String PROJECT = "project";

    private final String kind;
    private final String text;

    public ContextComponent(String kindValue, String textValue) {
        this.kind = kindValue == null || kindValue.length() == 0 ? SYSTEM : kindValue;
        this.text = textValue == null ? "" : textValue;
    }

    public String getKind() {
        return kind;
    }

    public String getText() {
        return text;
    }

    public boolean isEmpty() {
        return text.length() == 0;
    }

    /** Fixed rank used for canonical ordering. */
    public int rank() {
        if (SYSTEM.equals(kind)) {
            return 0;
        }
        if (APPLICATION.equals(kind)) {
            return 1;
        }
        if (WORKSPACE.equals(kind)) {
            return 2;
        }
        if (TOOLS.equals(kind)) {
            return 3;
        }
        if (PROJECT.equals(kind)) {
            return 4;
        }
        return 5;
    }
}
