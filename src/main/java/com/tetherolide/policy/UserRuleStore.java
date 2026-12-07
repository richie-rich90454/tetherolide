package com.tetherolide.policy;

import java.util.ArrayList;
import java.util.List;

/** Encodes user permission rules into one settings value and reads them back. */
public final class UserRuleStore {

    /** Settings key the permission rules are stored under. */
    public static final String SETTINGS_KEY = "policy.user.rules";

    private UserRuleStore() {
    }

    public static String encode(List<PermissionRule> rules) {
        StringBuilder text = new StringBuilder();
        if (rules == null) {
            return "";
        }
        for (int index = 0; index < rules.size(); index++) {
            PermissionRule rule = rules.get(index);
            if (rule == null) {
                continue;
            }
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(rule.encode());
        }
        return text.toString();
    }

    public static List<PermissionRule> decode(String value) {
        List<PermissionRule> rules = new ArrayList<PermissionRule>();
        if (value == null || value.length() == 0) {
            return rules;
        }
        String[] lines = value.split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            PermissionRule rule = PermissionRule.decode(lines[index]);
            if (rule != null) {
                rules.add(rule);
            }
        }
        return rules;
    }
}
