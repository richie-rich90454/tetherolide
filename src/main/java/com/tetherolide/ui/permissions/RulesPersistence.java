package com.tetherolide.ui.permissions;

import com.tetherolide.policy.PermissionRule;
import com.tetherolide.policy.UserRuleStore;
import java.util.List;

/** Encodes user rules into one setting value and reads them back. */
public final class RulesPersistence {

    /** Settings key the permission rules are stored under. */
    public static final String SETTINGS_KEY = UserRuleStore.SETTINGS_KEY;

    private RulesPersistence() {
    }

    public static String encodeRules(List<PermissionRule> rules) {
        return UserRuleStore.encode(rules);
    }

    public static List<PermissionRule> decodeRules(String value) {
        return UserRuleStore.decode(value);
    }
}
