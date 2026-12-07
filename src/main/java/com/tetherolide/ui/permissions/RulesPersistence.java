package com.tetherolide.ui.permissions;

import com.tetherolide.policy.PermissionRule;
import java.util.ArrayList;
import java.util.List;

/** Encodes user rules into one setting value and reads them back. */
public final class RulesPersistence {

    /** Settings key the permission rules are stored under. */
    public static final String SETTINGS_KEY = "policy.user.rules";

    private RulesPersistence() {
    }

    public static String encodeRules(List<PermissionRule> rules) {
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

    public static List<PermissionRule> decodeRules(String value) {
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
