package com.tetherolide.policy;

import com.tetherolide.provider.Json;
import java.io.IOException;
import java.util.Locale;

/** Maps a tool call to the permission operation that actually governs its action. */
public final class ToolOperation {

    private ToolOperation() {
    }

    public static String forCall(String tool, String arguments) {
        String name = tool == null ? "" : tool;
        if ("git".equals(name)) {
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
        if (name.startsWith("read")) {
            return "read";
        }
        if (name.startsWith("list")) {
            return "list";
        }
        if (name.startsWith("search")) {
            return "search";
        }
        if (name.startsWith("write")) {
            return "write";
        }
        if (name.startsWith("create")) {
            return "create";
        }
        if (name.startsWith("replace") || name.startsWith("edit")) {
            return "edit";
        }
        if (name.startsWith("move") || name.startsWith("rename")) {
            return "move";
        }
        if (name.startsWith("delete")) {
            return "delete";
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
