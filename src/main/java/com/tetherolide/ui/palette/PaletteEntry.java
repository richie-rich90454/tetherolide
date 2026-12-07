package com.tetherolide.ui.palette;

/** One selectable row in the command palette. */
public final class PaletteEntry {

    public static final String WORKSPACE = "workspace";
    public static final String COMMAND = "command";
    public static final String CONVERSATION = "conversation";
    public static final String KNOWLEDGE = "knowledge";
    public static final String SEARCH = "search";

    private final String kind;
    private final String label;
    private final String detail;
    private final String target;

    public PaletteEntry(String kindValue, String labelValue, String detailValue,
                        String targetValue) {
        this.kind = kindValue == null ? "" : kindValue;
        this.label = labelValue == null ? "" : labelValue;
        this.detail = detailValue == null ? "" : detailValue;
        this.target = targetValue == null ? "" : targetValue;
    }

    public String getKind() {
        return kind;
    }

    public String getLabel() {
        return label;
    }

    public String getDetail() {
        return detail;
    }

    public String getTarget() {
        return target;
    }

    /** Human readable group name shown beside the row. */
    public String getKindLabel() {
        if (WORKSPACE.equals(kind)) {
            return "Workspace";
        }
        if (COMMAND.equals(kind)) {
            return "Command";
        }
        if (CONVERSATION.equals(kind)) {
            return "Conversation";
        }
        if (KNOWLEDGE.equals(kind)) {
            return "Knowledge";
        }
        if (SEARCH.equals(kind)) {
            return "Search";
        }
        return "Result";
    }
}
