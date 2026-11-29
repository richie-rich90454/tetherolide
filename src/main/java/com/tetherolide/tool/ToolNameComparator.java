package com.tetherolide.tool;

import java.util.Comparator;

/** Orders tools by name without a lambda. */
public final class ToolNameComparator implements Comparator<Tool> {

    public int compare(Tool first, Tool second) {
        String firstName = first == null || first.name() == null ? "" : first.name();
        String secondName = second == null || second.name() == null ? "" : second.name();
        return firstName.compareTo(secondName);
    }
}
