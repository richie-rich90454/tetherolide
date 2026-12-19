package com.tetherolide.policy;

import com.tetherolide.provider.Json;
import java.io.IOException;
import java.util.Locale;

/** Maps a tool call to the permission operation that actually governs its action. */
public final class ToolOperation {

    private static final String[] PREFIXES = {
        "read", "list", "search", "write", "create", "replace", "edit", "move", "rename",
        "delete"
    };
    private static final String[] OPERATIONS = {
        "read", "list", "search", "write", "create", "edit", "edit", "move", "move", "delete"
    };

    private ToolOperation() {
    }

    public static String forCall(String tool, String arguments) {
        String name = tool == null ? "" : tool;
        if ("git".equals(name)) {
            return gitOperation(arguments);
        }
        return namedOperation(name);
    }

    private static String gitOperation(String arguments) {
        String action = field(arguments, "action");
        if (action.length() == 0) {
            action = field(arguments, "command");
        }
        if ("add".equals(action)) {
            return "git_add";
        }
        if ("commit".equals(action)) {
            return "git_commit";
        }
        if ("status".equals(action) || "diff".equals(action) || "log".equals(action)
                || "branch".equals(action)) {
            return "git_" + action;
        }
        if ("conflicts".equals(action)) {
            return "git_diff";
        }
        return "write";
    }

    private static String namedOperation(String name) {
        for (int index = 0; index < PREFIXES.length; index++) {
            if (name.startsWith(PREFIXES[index])) {
                return OPERATIONS[index];
            }
        }
        if ("run_command".equals(name)) {
            return "execute";
        }
        if ("delegate_subagent".equals(name)) {
            return "delegate";
        }
        return "network";
    }

    private static String field(String arguments, String key) {
        try {
            return Json.field(arguments, key).toLowerCase(Locale.ROOT);
        } catch (IOException error) {
            return "";
        }
    }
}
