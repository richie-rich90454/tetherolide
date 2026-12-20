package com.tetherolide.ui.permissions;

import com.tetherolide.policy.PermissionRule;

/** Formats rules and audit lines for display. Audit text is reduced to one line. */
public final class RuleDisplay {

    private RuleDisplay() {
    }

    public static String describe(PermissionRule rule) {
        if (rule == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        text.append(rule.getEffect() == null ? "ASK" : rule.getEffect().name());
        text.append("   tool=").append(value(rule.getTool()));
        text.append("   op=").append(value(rule.getOperation()));
        appendIfSet(text, "path", rule.getPathPattern());
        appendIfSet(text, "command", rule.getCommandPattern());
        appendIfSet(text, "file", rule.getFileType());
        appendIfSet(text, "mcp", rule.getMcpServer());
        appendIfSet(text, "mcpTool", rule.getMcpTool());
        appendIfSet(text, "workspace", rule.getWorkspace());
        appendIfSet(text, "project", rule.getProject());
        appendBounds(text, rule);
        text.append("   priority=").append(rule.getPriority());
        if (!rule.isEnabled()) {
            text.append("   disabled");
        }
        return text.toString();
    }

    /** Keeps audit rows single-line; the engine never records request paths or commands. */
    public static String auditLine(String raw) {
        if (raw == null) {
            return "";
        }
        String line = raw.replace('\n', ' ').replace('\r', ' ');
        if (line.length() > 400) {
            return line.substring(0, 400) + "...";
        }
        return line;
    }

    /** A short scope summary for the rule table: the dimensions that are not "*". */
    public static String scope(PermissionRule rule) {
        if (rule == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        appendIfSet(text, "path", rule.getPathPattern());
        appendIfSet(text, "command", rule.getCommandPattern());
        appendIfSet(text, "file", rule.getFileType());
        appendIfSet(text, "mcp", rule.getMcpServer());
        appendIfSet(text, "mcpTool", rule.getMcpTool());
        appendIfSet(text, "workspace", rule.getWorkspace());
        appendIfSet(text, "project", rule.getProject());
        if (text.length() == 0) {
            return "any";
        }
        return text.toString().trim();
    }

    private static void appendIfSet(StringBuilder text, String label, String pattern) {
        if (pattern != null && pattern.length() > 0 && !pattern.equals("*")) {
            text.append("   ").append(label).append('=').append(pattern);
        }
    }

    private static void appendBounds(StringBuilder text, PermissionRule rule) {
        if (rule.getMaxEstimatedTokens() >= 0L) {
            text.append("   tokens<=").append(rule.getMaxEstimatedTokens());
        }
        if (rule.getMaxEstimatedBytes() >= 0L) {
            text.append("   bytes<=").append(rule.getMaxEstimatedBytes());
        }
        if (rule.getMaxProcessCount() >= 0) {
            text.append("   processes<=").append(rule.getMaxProcessCount());
        }
    }

    private static String value(String text) {
        return text == null || text.length() == 0 ? "*" : text;
    }
}
